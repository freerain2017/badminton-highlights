"""Contract tests: the badminton action model is exactly three classes.

Run with: python -m unittest discover -s tools -p 'test_*.py'
"""
import importlib.util
import sys
import unittest
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
ROOT = TOOLS_DIR.parent
HUJI_DIR = ROOT / "huji-analysis"


def _load_generator():
    spec = importlib.util.spec_from_file_location(
        "generate_baseline", TOOLS_DIR / "generate_baseline.py"
    )
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class ActionTypeContractTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.generator = _load_generator()
        cls.action_type = cls.generator.huji().ActionType

    def test_enum_has_exactly_three_classes(self):
        self.assertEqual(
            {member.name for member in self.action_type},
            {"PLAY_BALL", "PICK_BALL", "TRANSITION"},
        )

    def test_enum_values_follow_reference_numbering(self):
        self.assertEqual(self.action_type.PLAY_BALL.value, 1)
        self.assertEqual(self.action_type.PICK_BALL.value, 2)
        self.assertEqual(self.action_type.TRANSITION.value, 3)

    def test_removed_classes_are_not_enum_members(self):
        names = {member.name for member in self.action_type}
        self.assertNotIn("FIRE_BALL", names)
        self.assertNotIn("PLAYBACK", names)

    def test_badminton_mapping_accepts_only_three_classes(self):
        mapping = self.generator.huji().classes_mapping
        self.assertEqual(set(mapping.values()), set(self.action_type))

    def test_fireball_and_playback_labels_are_rejected(self):
        for label in ("fireball", "fire_ball", "playback"):
            with self.subTest(label=label):
                with self.assertRaises(ValueError):
                    self.generator.resolve_action(label)


class PingPongRemovalTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.generator = _load_generator()
        cls.generator.huji()
        cls.constants = sys.modules["src.main.constant.autoclip_constant"]

    def test_ping_pong_module_files_are_gone(self):
        for filename in (
            "ping_pong_action_segment_detector.py",
            "pingpong_auto_clipper.py",
        ):
            with self.subTest(filename=filename):
                self.assertFalse((HUJI_DIR / filename).exists())

    def test_ping_pong_constants_are_gone(self):
        for name in (
            "PingPongAutoClipConfig",
            "ping_pong_classes_mapping",
            "ping_pong_merge_fire_ball_and_play_ball_classes_mapping",
        ):
            with self.subTest(name=name):
                self.assertFalse(hasattr(self.constants, name))

    def test_fireball_config_options_are_gone(self):
        for config in (
            self.constants.CommonAutoClipConfig,
            self.constants.BadmintonAutoClipConfig,
        ):
            with self.subTest(config=config.__name__):
                self.assertNotIn("fireball_max_seconds", config.model_fields)
                self.assertNotIn("merge_fire_ball_and_play_ball", config.model_fields)


class RemovedCategorySourceTest(unittest.TestCase):
    def test_source_has_no_removed_category_references(self):
        banned = (
            "ActionType.FIRE_BALL",
            "ActionType.PLAYBACK",
            "_clip_videos_to_dir_without_fire_ball",
            "_filter_match_segments_without_fire_ball",
        )
        sources = list(HUJI_DIR.glob("*.py")) + list(TOOLS_DIR.glob("*.py"))
        for path in sources:
            if path.name.startswith("test_"):
                continue  # contract tests quote the banned tokens on purpose
            text = path.read_text(encoding="utf-8")
            for token in banned:
                self.assertNotIn(token, text, f"{path.name} still contains {token}")


if __name__ == "__main__":
    unittest.main()
