"""Contract tests for the huji-analysis baseline generator.

Run with: python -m unittest discover -s tools -p 'test_*.py'
"""
import importlib.util
import unittest
from pathlib import Path
from types import SimpleNamespace

TOOLS_DIR = Path(__file__).resolve().parent
ROOT = TOOLS_DIR.parent


def _load_generator():
    spec = importlib.util.spec_from_file_location(
        "generate_baseline", TOOLS_DIR / "generate_baseline.py"
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def _seg(start: float, end: float) -> SimpleNamespace:
    return SimpleNamespace(start_seconds=start, end_seconds=end)


class BaselineBoundaryTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.generator = _load_generator()

    def test_reserve_header_and_tail(self):
        intervals = self.generator.build_intervals(
            [_seg(10.0, 20.0)], header=1.0, tail=1.0, min_duration=2.0
        )
        self.assertEqual(
            intervals,
            [{"index": 0, "startSeconds": 9.0, "endSeconds": 21.0, "durationSeconds": 12.0}],
        )

    def test_start_clamped_to_zero_then_shifted_half_second(self):
        # auto_clipper.py clamps to 0, then still applies the 0.5s gap rule.
        intervals = self.generator.build_intervals(
            [_seg(0.2, 5.0)], header=1.0, tail=0.0, min_duration=2.0
        )
        self.assertEqual(intervals[0]["startSeconds"], 0.5)

    def test_adjacent_segment_gets_half_second_gap(self):
        intervals = self.generator.build_intervals(
            [_seg(10.0, 20.0), _seg(20.0, 30.0)],
            header=1.0, tail=1.0, min_duration=2.0,
        )
        self.assertEqual(len(intervals), 2)
        self.assertEqual(intervals[1]["startSeconds"], 21.5)
        self.assertGreater(intervals[1]["startSeconds"], intervals[0]["endSeconds"])

    def test_overlapped_segment_skipped(self):
        intervals = self.generator.build_intervals(
            [_seg(10.0, 20.0), _seg(15.0, 18.0)],
            header=0.0, tail=0.0, min_duration=2.0,
        )
        self.assertEqual(len(intervals), 1)
        self.assertEqual(intervals[0]["endSeconds"], 20.0)

    def test_short_segment_filtered(self):
        intervals = self.generator.build_intervals(
            [_seg(10.0, 11.0)], header=0.0, tail=0.0, min_duration=2.0
        )
        self.assertEqual(intervals, [])

    def test_indices_are_sequential(self):
        intervals = self.generator.build_intervals(
            [_seg(10.0, 20.0), _seg(30.0, 40.0), _seg(50.0, 60.0)],
            header=0.0, tail=0.0, min_duration=2.0,
        )
        self.assertEqual([i["index"] for i in intervals], [0, 1, 2])


class BaselineLabelMappingTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.generator = _load_generator()

    def test_pickball_maps_to_pick_ball(self):
        label = self.generator.resolve_action("pickball")
        self.assertEqual(label.name, "PICK_BALL")

    def test_playball_maps_to_play_ball(self):
        label = self.generator.resolve_action("playball")
        self.assertEqual(label.name, "PLAY_BALL")

    def test_transition_maps_to_transition(self):
        label = self.generator.resolve_action("transition")
        self.assertEqual(label.name, "TRANSITION")

    def test_unknown_label_raises(self):
        with self.assertRaises(ValueError):
            self.generator.resolve_action("fireball")


class BaselinePayloadTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.generator = _load_generator()

    def test_payload_records_model_and_parameters(self):
        payload = self.generator.build_payload(
            video=Path("sample.mp4"),
            duration=100.0,
            points=[SimpleNamespace(action_type=self.generator.resolve_action("playball"))],
            play_segments=[_seg(10.0, 20.0)],
            intervals=[{"index": 0, "startSeconds": 9.0, "endSeconds": 21.0, "durationSeconds": 12.0}],
            model="badminton_doubles",
            fps=6,
            header=1.0,
            tail=1.0,
            min_duration=2.0,
        )
        self.assertEqual(payload["model"], "badminton_doubles")
        self.assertEqual(payload["parameters"]["sampleFps"], 6)
        self.assertEqual(payload["parameters"]["reserveHeaderSeconds"], 1.0)
        self.assertEqual(payload["actionPointCount"], 1)
        self.assertEqual(payload["actionCounts"], {"PLAY_BALL": 1})
        self.assertEqual(payload["baselineSegmentCount"], 1)
        self.assertEqual(payload["totalClippedSeconds"], 12.0)
        self.assertAlmostEqual(payload["coverageRatio"], 0.12)
        self.assertNotIn("generatedAt", payload)  # injected by generate(), not payload()

    def test_payload_handles_zero_duration(self):
        payload = self.generator.build_payload(
            video=Path("empty.mp4"), duration=0.0, points=[],
            play_segments=[], intervals=[], model="badminton_singles",
            fps=6, header=1.0, tail=1.0, min_duration=2.0,
        )
        self.assertEqual(payload["coverageRatio"], 0.0)


if __name__ == "__main__":
    unittest.main()
