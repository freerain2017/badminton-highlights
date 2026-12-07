"""Generate a huji-analysis baseline segment list for a video.

Reuses the algorithm files copied into huji-analysis/ (ncnn predictor, action
label mapping, BadmintonActionSegmentDetector, clip boundary rules) without
requiring the Kafka/COS server stack.

Usage:
    python tools/generate_baseline.py --video downloads/BV1ET421y7kf.mp4 \
        --model doubles
"""
import argparse
import importlib.util
import json
import logging
import shutil
import subprocess
import sys
import tempfile
import types
from collections import Counter
from multiprocessing import Pool
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace

ROOT = Path(__file__).resolve().parent.parent
HUJI_DIR = ROOT / "huji-analysis"
MODEL_ROOT = ROOT / "assets/ncnn_models/badminton"
DEFAULT_OUTPUT_DIR = ROOT / "tools/test-footage"
FFMPEG_FALLBACK = Path("D:/ffmpeg-9.1-essentials_build/bin")

_HUJI = None
_PREDICTOR = None
_CLASS_MAPPING = None


def _load_real_module(module_name: str, file_name: str) -> types.ModuleType:
    path = HUJI_DIR / file_name
    spec = importlib.util.spec_from_file_location(module_name, path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[module_name] = module
    spec.loader.exec_module(module)
    return module


def load_huji_modules() -> SimpleNamespace:
    """Set up a minimal src.main package so the copied huji scripts can be imported."""
    for name in (
        "src", "src.main", "src.main.config", "src.main.constant",
        "src.main.core", "src.main.service", "src.main.pojo", "src.main.utils",
    ):
        package = types.ModuleType(name)
        package.__path__ = []
        sys.modules[name] = package

    logger_module = types.ModuleType("src.main.logger")
    logger_module.LOG = logging.getLogger("huji-baseline")
    sys.modules["src.main.logger"] = logger_module

    config_module = types.ModuleType("src.main.config.config")

    class ModelConfig:
        def __init__(self, predict_model_path: str) -> None:
            self.predict_model_path = predict_model_path

    class LargeModelServiceConfig:
        def __init__(self, models: dict, debug: bool = False) -> None:
            self.models = models
            self.debug = debug

    config_module.ModelConfig = ModelConfig
    config_module.LargeModelServiceConfig = LargeModelServiceConfig
    sys.modules["src.main.config.config"] = config_module

    pojo_module = types.ModuleType("src.main.pojo.video_clip_vo")

    class VideoSegmentInfo:
        def __init__(self, video_path: str, start_time: float, end_time: float) -> None:
            self.video_path = video_path
            self.start_time = start_time
            self.end_time = end_time

    pojo_module.VideoSegmentInfo = VideoSegmentInfo
    sys.modules["src.main.pojo.video_clip_vo"] = pojo_module

    utils_module = types.ModuleType("src.main.utils.video_utils")

    def interval_extract_frames(*args, **kwargs):  # pragma: no cover
        raise NotImplementedError("baseline driver extracts frames with ffmpeg directly")

    utils_module.interval_extract_frames = interval_extract_frames
    sys.modules["src.main.utils.video_utils"] = utils_module

    constants = _load_real_module("src.main.constant.autoclip_constant", "autoclip_constant.py")
    _load_real_module("src.main.core.action_segment_detector", "action_segment_detector.py")
    detector_module = _load_real_module(
        "src.main.core.badminton_action_segment_detector", "badminton_action_segment_detector.py"
    )
    service_module = _load_real_module(
        "src.main.service.large_model_service", "large_model_service.py"
    )
    return SimpleNamespace(
        ActionType=constants.ActionType,
        PredictedFrameInfo=constants.PredictedFrameInfo,
        classes_mapping=constants.badminton_classes_mapping,
        BadmintonActionSegmentDetector=detector_module.BadmintonActionSegmentDetector,
        LargeModelService=service_module.LargeModelService,
        ModelConfig=config_module.ModelConfig,
        LargeModelServiceConfig=config_module.LargeModelServiceConfig,
    )


def huji() -> SimpleNamespace:
    global _HUJI
    if _HUJI is None:
        _HUJI = load_huji_modules()
    return _HUJI


def resolve_action(name: str):
    """Map a metadata.yaml class name to ActionType (never map by index)."""
    mapping = huji().classes_mapping
    if name not in mapping:
        raise ValueError(f"Unknown badminton action label: {name}")
    return mapping[name]


def build_intervals(segments, header: float, tail: float, min_duration: float):
    """Verbatim port of auto_clipper._clip_videos_to_dir_without_fire_ball bounds."""
    intervals = []
    last_end = 0.0
    for seg in segments:
        start = max(max(seg.start_seconds - header, 0.0), last_end)
        if start - last_end < 0.5:
            start += 0.5
        end = seg.end_seconds + tail
        if end < last_end:
            continue
        if end - start >= min_duration:
            intervals.append(
                {
                    "index": len(intervals),
                    "startSeconds": round(start, 3),
                    "endSeconds": round(end, 3),
                    "durationSeconds": round(end - start, 3),
                }
            )
        last_end = end
    return intervals


def build_payload(
    video: Path,
    duration: float,
    points,
    play_segments,
    intervals,
    model: str,
    fps: int,
    header: float,
    tail: float,
    min_duration: float,
) -> dict:
    total = sum(i["durationSeconds"] for i in intervals)
    return {
        "source": "huji-analysis (local copied modules, ncnn badminton model)",
        "videoPath": str(video),
        "videoDurationSeconds": round(duration, 3),
        "model": model,
        "parameters": {
            "sampleFps": fps,
            "windowIntervalSeconds": 2.0,
            "windowMinPlayBallFrames": 6,
            "reserveHeaderSeconds": header,
            "reserveTailSeconds": tail,
            "minimumDurationSingleRound": min_duration,
            "removeReplay": False,
        },
        "actionPointCount": len(points),
        "actionCounts": dict(Counter(p.action_type.name for p in points)),
        "playSegmentCount": len(play_segments),
        "playSegments": [
            {"startSeconds": round(s.start_seconds, 3), "endSeconds": round(s.end_seconds, 3)}
            for s in play_segments
        ],
        "baselineSegmentCount": len(intervals),
        "baselineSegments": intervals,
        "totalClippedSeconds": round(total, 3),
        "coverageRatio": round(total / duration, 4) if duration else 0.0,
    }


def _tool(name: str) -> str:
    found = shutil.which(name)
    if found:
        return found
    fallback = FFMPEG_FALLBACK / f"{name}.exe"
    if fallback.exists():
        return str(fallback)
    raise FileNotFoundError(f"Cannot find {name}; install it or adjust FFMPEG_FALLBACK")


def _init_worker(param_path: str) -> None:
    global _PREDICTOR, _CLASS_MAPPING
    modules = huji()
    _CLASS_MAPPING = modules.classes_mapping
    _PREDICTOR = modules.LargeModelService(
        modules.LargeModelServiceConfig(
            models={"m": modules.ModelConfig(predict_model_path=param_path)}
        )
    ).get_predictor("m")


def _predict_one(frame_path: str) -> int:
    return int(_PREDICTOR.predict(frame_path, _CLASS_MAPPING).value)


def generate(
    video: Path,
    model: str,
    out: Path,
    fps: int = 6,
    workers: int = 5,
    header: float = 1.0,
    tail: float = 1.0,
    min_duration: float = 2.0,
    frames_dir: Path | None = None,
) -> dict:
    modules = huji()
    model_dir = MODEL_ROOT / model
    param_path = model_dir / "model.ncnn.param"
    if not param_path.exists():
        raise FileNotFoundError(f"Model not found: {param_path}")

    probe = subprocess.run(
        [_tool("ffprobe"), "-v", "error", "-show_entries", "format=duration",
         "-of", "default=noprint_wrappers=1:nokey=1", str(video)],
        capture_output=True, text=True, check=True,
    )
    duration = float(probe.stdout.strip())

    own_dir = None
    if frames_dir is None:
        own_dir = tempfile.TemporaryDirectory(prefix="baseline_frames_")
        frames_dir = Path(own_dir.name)
    frames_dir.mkdir(parents=True, exist_ok=True)
    frames = sorted(frames_dir.glob("*.jpg"))
    if not frames:
        print(f"Extracting frames at {fps} fps -> {frames_dir}", flush=True)
        subprocess.run(
            [_tool("ffmpeg"), "-v", "error", "-i", str(video), "-vf", f"fps={fps}",
             "-q:v", "3", str(frames_dir / "%06d.jpg")],
            check=True,
        )
        frames = sorted(frames_dir.glob("*.jpg"))
    print(f"Frames: {len(frames)}", flush=True)

    with Pool(processes=workers, initializer=_init_worker, initargs=(str(param_path),)) as pool:
        labels = pool.map(_predict_one, [str(f) for f in frames], chunksize=32)

    points = [
        modules.PredictedFrameInfo(
            action_type=modules.ActionType(label), seconds=i / fps
        )
        for i, label in enumerate(labels)
    ]
    detector = modules.BadmintonActionSegmentDetector(is_ignore_playback=False)
    play_segments = detector.convert_action_point_to_game_segments(points)[1]
    intervals = build_intervals(play_segments, header, tail, min_duration)

    payload = build_payload(
        video=video, duration=duration, points=points, play_segments=play_segments,
        intervals=intervals, model=f"badminton_{model}", fps=fps,
        header=header, tail=tail, min_duration=min_duration,
    )
    payload["generatedAt"] = datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds")
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(payload, indent=2, ensure_ascii=False), encoding="utf-8")
    print(
        f"Wrote {out}: {len(intervals)} baseline segments, "
        f"{payload['totalClippedSeconds']}s clipped", flush=True
    )
    if own_dir is not None:
        own_dir.cleanup()
    return payload


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--video", required=True, type=Path)
    ap.add_argument("--model", choices=("singles", "doubles"), default="doubles")
    ap.add_argument("--out", type=Path, default=None)
    ap.add_argument("--fps", type=int, default=6)
    ap.add_argument("--workers", type=int, default=5)
    ap.add_argument("--header", type=float, default=1.0)
    ap.add_argument("--tail", type=float, default=1.0)
    ap.add_argument("--min-duration", type=float, default=2.0)
    ap.add_argument("--frames-dir", type=Path, default=None,
                    help="Reuse extracted frames from this directory")
    args = ap.parse_args()

    out = args.out or DEFAULT_OUTPUT_DIR / f"{args.video.stem}.baseline.json"
    generate(
        video=args.video, model=args.model, out=out, fps=args.fps, workers=args.workers,
        header=args.header, tail=args.tail, min_duration=args.min_duration,
        frames_dir=args.frames_dir,
    )


if __name__ == "__main__":
    main()
