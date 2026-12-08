# Генерация офлайн-озвучки Konspekt

Озвучка создаётся **один раз** через Yandex SpeechKit, после чего OGG/Opus-файлы лежат в assets приложения и воспроизводятся без интернета. В APK не попадают ключи и сетевой TTS.

## 1. Подготовить доступ к SpeechKit

В Yandex Cloud:
1. Создать каталог (folder) или выбрать существующий.
2. Создать сервисный аккаунт и выдать ему роль \`ai.speechkit-tts.user\`.
3. Создать API-ключ для сервисного аккаунта либо получить IAM-токен.
4. Сохранить ID каталога.

Документация: https://aistudio.yandex.ru/ru/docs/speechkit/tts/quickstart

## 2. Задать переменные в PowerShell

\`\`\`powershell
$env:YANDEX_IAM_TOKEN = "ВАШ_IAM_ТОКЕН"
$env:YANDEX_FOLDER_ID = "ID_КАТАЛОГА"
\`\`\`

Не вставлять токен в исходники, GitHub, JSON или APK.

## 3. Проверить женский голос на одном вопросе

Из корня репозитория:

\`\`\`powershell
python tools/generate_speech_audio.py --voice jane --preview
\`\`\`

Файлы появятся в \`app/src/main/assets/speech/\`, манифест теста — \`speech_preview_manifest.json\`. Для второго тембра:

\`\`\`powershell
python tools/generate_speech_audio.py --voice omazh --preview
\`\`\`

Прослушать оба OGG-файла. По умолчанию выбран \`jane\`.

## 4. Сгенерировать все 94 записи

После выбора голоса:

\`\`\`powershell
python tools/generate_speech_audio.py --voice jane
\`\`\`

Скрипт озвучивает только записи из \`speech_manifest.json\`, сохраняет каждый фрагмент отдельным OGG/Opus и создаёт \`speech_audio_manifest.json\`. Уже готовые файлы пропускаются, поэтому прерванную генерацию можно продолжить повторным запуском.

Текст разбивается на фрагменты до 4300 символов, чтобы укладываться в лимит API v1. Исходные учебные JSON не изменяются. В манифесте уже исключены 37 практических заданий по фармакологии; восемь практических заданий по здоровью детей остаются в озвучке.

## Примечания

- Нужен Python 3.10+; сторонние Python-пакеты не требуются.
- API v1: https://aistudio.yandex.ru/ru/docs/speechkit/tts/request
- Голоса: https://aistudio.yandex.ru/ru/docs/speechkit/tts/voices
- Генерация платная по тарифам Yandex Cloud. Перед полной генерацией проверьте тестовый фрагмент и текущие цены.
- Не коммитьте IAM-токен или API-ключ.