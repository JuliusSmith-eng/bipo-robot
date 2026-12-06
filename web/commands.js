/* Словарь Бипо: что он понимает и как реагирует.
   Меняй смело: фразы пишутся маленькими буквами, без знаков препинания.
   Слово должно быть в словаре русской модели Vosk, иначе оно молча игнорируется
   (проверка в CI: scripts/check_words.py).

   name    — как Бипо слышит своё имя. Слова «бипо» в модели нет, поэтому похожие варианты.
   commands — фразы и реакция на них:
     emotion  — эмоция на лице (neutral, happy, sad, angry, surprised, sleepy, asleep, curious, love, dizzy)
     say      — что сказать (одно слово выбирается случайно); пусто — только писк
     special  — особое поведение: sleep, wake, dance, clock, quiet, look, owner,
                parrot (выучить слово), babble (сказать выученное),
                night (ночной режим: экран гаснет, микрофон выключается до утра)
     mind     — как это влияет на настроение (mind.js): praise, scold, play, greet; по умолчанию talk
*/
window.BIPO_COMMANDS = {
  name: ["бип", "би по", "биби", "робот"],

  commands: [
    { phrases: ["привет", "здравствуй", "приветик", "хай"], emotion: "happy", mind: "greet", say: ["привет!", "ура!"] },
    { phrases: ["пока", "до свидания"], emotion: "sad", say: ["пока...", "ой..."] },
    { phrases: ["доброе утро"], emotion: "happy", special: "wake", say: ["утро!", "ура!"] },
    { phrases: ["спокойной ночи", "ночной режим", "иди спать до утра"], special: "night" },
    { phrases: ["спать", "спи", "иди спать", "отдыхай"], emotion: "sleepy", special: "sleep", say: ["спать..."] },
    { phrases: ["проснись", "вставай", "подъём"], special: "wake", say: ["а?", "ой!"] },
    { phrases: ["танцуй", "потанцуй", "давай танцевать", "давай поиграем", "поиграем"], special: "dance", mind: "play", say: ["ура!"] },
    { phrases: ["молодец", "умница", "хороший", "хороший робот", "ты молодец"], emotion: "love", mind: "praise", say: ["ура!", "мур"] },
    { phrases: ["плохой", "нельзя", "фу", "плохой робот"], emotion: "sad", mind: "scold", say: ["ой...", "нет..."] },
    { phrases: ["смотри на меня", "посмотри на меня", "смотри"], emotion: "surprised", special: "look", say: ["а?"] },
    { phrases: ["как дела", "как ты"], emotion: "happy", say: ["хорошо!", "супер!"] },
    { phrases: ["как тебя зовут", "кто ты", "ты кто"], emotion: "happy", say: ["Бипо!", "я Бипо!"] },
    { phrases: ["я тебя люблю", "люблю тебя", "ты милый"], emotion: "love", mind: "praise", say: ["мур", "люблю!"] },
    { phrases: ["повторяй", "повтори", "запомни", "послушай", "запомни слово"], special: "parrot" },
    { phrases: ["скажи что-нибудь", "поговори", "скажи слово", "что ты знаешь"], special: "babble" },
    { phrases: ["как меня зовут", "кто я", "ты меня знаешь"], special: "owner" },
    { phrases: ["который час", "сколько времени", "время"], special: "clock" },
    { phrases: ["спасибо"], emotion: "happy", say: ["пожалуйста!"] },
    { phrases: ["тихо", "замолчи", "помолчи", "не шуми"], emotion: "sad", special: "quiet", say: [] },
    { phrases: ["скучно", "мне скучно"], emotion: "curious", special: "dance", mind: "play", say: ["играть!"] },
    { phrases: ["злой", "ты злой"], emotion: "angry", say: ["нет!"] },
    { phrases: ["ого", "вау"], emotion: "surprised", say: ["ого!"] }
  ]
};
