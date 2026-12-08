import unittest

from tools.generate_speech_audio import entry_text, split_text


class SplitTextTests(unittest.TestCase):
    def test_empty_text_returns_no_chunks(self):
        self.assertEqual(split_text(" \n "), [])

    def test_keeps_short_text_unchanged(self):
        self.assertEqual(split_text("Вопрос. Ответ."), ["Вопрос. Ответ."])

    def test_splits_long_text_without_losing_content(self):
        source = ("слово " * 900).strip()
        chunks = split_text(source, 430)
        self.assertGreater(len(chunks), 1)
        self.assertTrue(all(len(chunk) <= 430 for chunk in chunks))
        self.assertEqual(" ".join(chunks), source)

    def test_prefers_paragraph_boundaries(self):
        chunks = split_text("Первый абзац.\n\nВторой абзац.", 100)
        self.assertEqual(chunks, ["Первый абзац.\n\nВторой абзац."])

    def test_entry_text_contains_question_and_answer(self):
        text = entry_text({
            "id": "test.001", "number": "1",
            "question": "Вопрос", "answer": "Ответ",
        })
        self.assertEqual(text, "Вопрос 1. Вопрос\n\nОтвет.\nОтвет")

    def test_entry_text_rejects_missing_answer(self):
        with self.assertRaises(ValueError):
            entry_text({"id": "test.001", "question": "Вопрос", "answer": ""})


if __name__ == "__main__":
    unittest.main()
