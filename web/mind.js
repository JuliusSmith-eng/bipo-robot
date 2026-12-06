/* Характер и память Бипо.
   Здесь нет рисования: только числа и решения. Лицо (index.html) сообщает сюда события
   («погладили», «похвалили», «стемнело») и спрашивает, как себя вести.

   Шкалы 0..100:
     joy      — радость
     energy   — бодрость (падает днём и в темноте, восстанавливается во сне)
     bond     — привязанность к хозяину
     boredom  — скука (растёт, когда с Бипо долго не общаются)
   xp — опыт дружбы, растёт как у тамагочи; из него считается уровень дружбы.
   Всё хранится в localStorage телефона и переживает перезапуск. */
window.BipoMind = (function () {
  "use strict";
  var KEY = "bipoMind";
  var HOUR = 3600 * 1000;

  function fresh() {
    return {
      v: 1, joy: 60, energy: 80, bond: 15, boredom: 20, xp: 0,
      owner: "",            // имя хозяина
      born: Date.now(),
      lastSeen: 0,          // когда с Бипо последний раз общались
      arrivals: [],         // в котором часу хозяин обычно приходит
      praise: {},           // за что хвалили: { dance: 3, clock: 1 }
      scold: {}             // за что ругали
    };
  }
  function load() {
    try {
      var o = JSON.parse(localStorage.getItem(KEY));
      if (o && o.v === 1) {
        var d = fresh(), k;
        for (k in d) if (o[k] === undefined) o[k] = d[k];
        return o;
      }
    } catch (e) {}
    return fresh();
  }
  var m = load();
  var lastAction = null, lastActionAt = 0;

  function save() { try { localStorage.setItem(KEY, JSON.stringify(m)); } catch (e) {} }
  function clamp(v) { return v < 0 ? 0 : v > 100 ? 100 : v; }
  function add(k, d) { m[k] = clamp(m[k] + d); }

  /* Раз в несколько секунд: время идёт, настроение меняется само.
     ctx = { asleep: bool, dark: bool, idleSec: секунд без общения } */
  function tick(sec, ctx) {
    var h = sec / 3600;
    if (ctx.asleep) add("energy", 40 * h);
    else add("energy", -(ctx.dark ? 25 : 7) * h);
    if (!ctx.asleep && ctx.idleSec > 60) add("boredom", 45 * h);
    else add("boredom", -20 * h);
    add("joy", (50 - m.joy) * 0.15 * h);                       // радость медленно возвращается к середине
    if (m.boredom > 70) add("joy", -10 * h);
    if (ctx.idleSec > 6 * 3600) add("bond", -0.5 * h);           // долго никого нет — немного забывает
  }

  /* События от лица. Возвращает true, если хозяин вернулся после долгого отсутствия. */
  var EFFECTS = {
    tap:    { joy: 1,   boredom: -4,  xp: 0.2 },
    pet:    { joy: 4,   boredom: -8,  bond: 1,   xp: 1 },
    talk:   { joy: 1,   boredom: -8,  bond: 0.3, xp: 0.5 },
    praise: { joy: 10,  boredom: -5,  bond: 3,   xp: 3 },
    scold:  { joy: -12, boredom: -5 },
    shake:  { joy: -6,  energy: 4 },
    greet:  { joy: 8,   bond: 1,   xp: 1 },
    play:   { joy: 6,   boredom: -25, energy: -3, xp: 1 }
  };
  function event(kind) {
    var e = EFFECTS[kind] || {}, k, now = Date.now();
    for (k in e) {
      if (k === "xp") m.xp += e.xp;
      else add(k, e[k]);
    }
    // Похвалу и ругань относим к тому, что Бипо делал в последние 15 секунд.
    if ((kind === "praise" || kind === "scold") && lastAction && now - lastActionAt < 15000) {
      var book = kind === "praise" ? m.praise : m.scold;
      book[lastAction] = (book[lastAction] || 0) + 1;
    }
    var welcome = m.lastSeen > 0 && now - m.lastSeen > 0.5 * HOUR;
    if (welcome) {
      m.arrivals.push(new Date().getHours());
      if (m.arrivals.length > 20) m.arrivals.shift();
      add("joy", 15); m.xp += 2;
    }
    m.lastSeen = now;
    save();
    return welcome;
  }

  // Бипо сделал что-то сам (станцевал, показал часы) — запомним, чтобы понять, за что хвалят.
  function did(action) { lastAction = action; lastActionAt = Date.now(); }

  function level() { return Math.floor(Math.sqrt(m.xp / 5)); }

  /* Общее настроение одним словом — от него зависит характер. */
  function mood() {
    if (m.energy < 20) return "tired";
    if (m.joy < 30) return "sad";
    if (m.boredom > 70) return "bored";
    if (m.joy > 75) return "happy";
    return "calm";
  }

  /* Что сделать, пока никто не трогает. Чем больше хвалили за действие — тем чаще оно. */
  var IDLE = {
    //            calm happy sad bored tired
    look:       [3,   2,    2,  2,    1],
    curious:    [3,   2,    1,  3,    0.5],
    happy:      [2,   4,    0.3, 1,   0.5],
    sad:        [0.3, 0,    3,  1,    0.5],
    clock:      [1,   1,    1,  1,    0.5],
    dance:      [0.2, 1,    0,  1.5,  0],
    sleepy:     [0.3, 0.2,  1,  0.5,  4],
    sigh:       [0.2, 0,    1.5, 3,   1],
    parrot:     [0.8, 1.5,  0.3, 2,   0.2]   // сказать выученное слово (если есть)
  };
  var MOODS = ["calm", "happy", "sad", "bored", "tired"];
  function pickIdle() {
    var col = MOODS.indexOf(mood()), total = 0, w = {}, a;
    for (a in IDLE) {
      var p = m.praise[a] || 0, s = m.scold[a] || 0;
      w[a] = IDLE[a][col] * (1 + 0.25 * Math.min(p, 8)) / (1 + 0.5 * Math.min(s, 10));
      total += w[a];
    }
    var r = Math.random() * total;
    for (a in w) { r -= w[a]; if (r <= 0) return a; }
    return "look";
  }

  /* Обычный час прихода хозяина (медиана) или -1, если ещё не знает. */
  function usualArrival() {
    if (m.arrivals.length < 3) return -1;
    var a = m.arrivals.slice().sort(function (x, y) { return x - y; });
    return a[Math.floor(a.length / 2)];
  }

  function setOwner(name) { m.owner = String(name || "").trim().slice(0, 30); save(); }
  function reset() { m = fresh(); save(); }

  return {
    get: function () { return m; },
    tick: tick, event: event, did: did, save: save,
    level: level, mood: mood, pickIdle: pickIdle, usualArrival: usualArrival,
    setOwner: setOwner, reset: reset
  };
})();
