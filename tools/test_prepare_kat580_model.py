import unittest

from tools.prepare_kat580_model import resolve_language


class ResolveLanguageTests(unittest.TestCase):
    def test_reads_language_code_from_kat580_config(self):
        self.assertEqual(resolve_language({"code": "ru-RU"}), "ru-RU")

    def test_prefers_machine_language_code_over_display_name(self):
        self.assertEqual(
            resolve_language({"name_english": "Russian", "code": "ru-RU"}),
            "ru-RU",
        )

    def test_rejects_missing_language_label(self):
        with self.assertRaises(ValueError):
            resolve_language({})


if __name__ == "__main__":
    unittest.main()
