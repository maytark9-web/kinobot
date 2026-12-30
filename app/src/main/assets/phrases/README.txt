Voice pack / حزمة الأصوات

Drop one audio clip per phrase id here. File name = the id from Phrases.kt, extension ogg, mp3,
wav or m4a. Example:

    ok.ogg            -> «تمام»
    didnt_hear.ogg    -> «مش سامعك»
    alarm_set.ogg     -> «المنبه اتظبط»

Ids (see app/src/main/java/ai/maytark/kinobot/Phrases.kt):
ok, on_it, alarm_setting, alarm_set, timer_started, didnt_hear, say_again,
didnt_understand, calling, message_sent, one_moment, anything_else, done

Rules:
- A clip that exists plays instead of the device TTS. A missing clip is fine: the app speaks the
  Arabic text written next to the id in Phrases.kt.
- Record 16-bit mono, 44.1 kHz. Keep each clip short (under 4 seconds) and normalise the loudness.
- Dynamic text (reading a message, a transcript, a contact name) always uses device TTS and never
  a clip.
- Adding a new fixed line: add the id and its text to Phrases.kt, then drop <id>.ogg here.
