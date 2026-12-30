/* Christmas Wonderland — Scrollytelling Atmosphere Engine, Ambient Snow, Sticky Theater, Triple Cinema & 37-Element Codex */
(function (global) {
  'use strict';

  const DATA = global.CHRISTMAS_DATA;

  function $(id) { return document.getElementById(id); }
  function clamp(v, lo, hi) { return v < lo ? lo : v > hi ? hi : v; }
  function lerp(a, b, t) { return a + (b - a) * t; }
  function smoothstep(e0, e1, x) {
    const t = clamp((x - e0) / (e1 - e0), 0, 1);
    return t * t * (3 - 2 * t);
  }
  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;');
  }

  // Opening Deep Hearth Pine (#0C1713) -> Warm Nordic Birch Linen (#F5EFE4)
  const OPENING_STOPS = [
    { t: 0.00, bg: [12, 23, 19],    ink: [243, 237, 226], inkAlpha: 0.66, lineAlpha: 0.17, accent: [226, 185, 116], drawer: [16, 30, 25] },
    { t: 0.42, bg: [28, 41, 35],    ink: [240, 234, 222], inkAlpha: 0.62, lineAlpha: 0.16, accent: [216, 174, 104], drawer: [24, 36, 30] },
    { t: 0.66, bg: [236, 229, 217], ink: [19, 38, 30],    inkAlpha: 0.62, lineAlpha: 0.15, accent: [158, 115, 50],  drawer: [238, 232, 220] },
    { t: 1.00, bg: [245, 239, 228], ink: [19, 38, 30],    inkAlpha: 0.60, lineAlpha: 0.14, accent: [158, 115, 50],  drawer: [241, 235, 224] }
  ];

  // Birch Linen (#F5EFE4) -> Deep Spruce Velvet (#13221C) -> Midnight Aurora Pine (#0B1310)
  const NIGHT_STOPS = [
    { t: 0.00, bg: [245, 239, 228], ink: [19, 38, 30],    inkAlpha: 0.60, lineAlpha: 0.14, accent: [158, 115, 50],  drawer: [241, 235, 224] },
    { t: 0.30, bg: [235, 228, 215], ink: [19, 38, 30],    inkAlpha: 0.60, lineAlpha: 0.14, accent: [152, 110, 46],  drawer: [232, 225, 212] },
    { t: 0.56, bg: [24, 40, 34],    ink: [241, 235, 224], inkAlpha: 0.66, lineAlpha: 0.16, accent: [218, 178, 110], drawer: [18, 31, 26] },
    { t: 1.00, bg: [11, 19, 16],    ink: [243, 237, 226], inkAlpha: 0.64, lineAlpha: 0.15, accent: [226, 185, 116], drawer: [14, 24, 20] }
  ];

  function sampleStops(stops, mix) {
    const m = clamp(mix, 0, 1);
    let a = stops[0], b = stops[stops.length - 1];
    for (let i = 0; i < stops.length - 1; i++) {
      if (m >= stops[i].t && m <= stops[i + 1].t) {
        a = stops[i]; b = stops[i + 1]; break;
      }
    }
    const u = smoothstep(0, 1, (m - a.t) / (b.t - a.t || 1));
    const rgb = (c1, c2) => [
      Math.round(lerp(c1[0], c2[0], u)),
      Math.round(lerp(c1[1], c2[1], u)),
      Math.round(lerp(c1[2], c2[2], u))
    ];
    return {
      bg: rgb(a.bg, b.bg),
      ink: rgb(a.ink, b.ink),
      accent: rgb(a.accent, b.accent),
      drawer: rgb(a.drawer, b.drawer),
      inkAlpha: lerp(a.inkAlpha, b.inkAlpha, u),
      lineAlpha: lerp(a.lineAlpha, b.lineAlpha, u)
    };
  }

  let lang = 'zh';
  let wb = null;
  let audio = null;
  let latestWbState = null;

  let activeCodexCategory = 'all';
  let codexQuery = '';
  let selectedCodexId = 'fireplace';
  let activeTheaterIdx = 0;
  let lightboxItems = [];
  let lightboxIndex = 0;

  let curScrollY = 0;
  let targetScrollY = 0;

  function elName(id) {
    const el = DATA.ELEMENT_BY_ID[id];
    if (!el) return id;
    return lang === 'en' ? el.nameEn : el.nameZh;
  }

  function orbCss(el) {
    return 'background: radial-gradient(circle at 32% 28%, #FFFDF7 0%, ' + el.accentColor + ' 32%, ' + el.primaryColor + ' 88%);';
  }

  /* =========================================================
     Gentle Full-Viewport Winter Snow Dust Canvas (Dark Acts)
     ========================================================= */
  function startAmbientSnow() {
    const canvas = $('ambient-snow');
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    let w = 0, h = 0;
    const motes = [];
    for (let i = 0; i < 42; i++) {
      motes.push({
        x: Math.random(),
        y: Math.random(),
        r: 0.9 + Math.random() * 1.9,
        vy: 0.008 + Math.random() * 0.018,
        vx: (Math.random() - 0.5) * 0.008,
        gold: Math.random() < 0.34,
        phase: Math.random() * Math.PI * 2
      });
    }
    function resize() {
      w = global.innerWidth;
      h = global.innerHeight;
      canvas.width = w;
      canvas.height = h;
    }
    resize();
    global.addEventListener('resize', resize);

    let last = 0;
    function frame(ts) {
      if (!last) last = ts;
      const dt = Math.min((ts - last) / 1000, 0.05);
      last = ts;
      ctx.clearRect(0, 0, w, h);
      for (let i = 0; i < motes.length; i++) {
        const m = motes[i];
        m.y += m.vy * dt;
        m.x += (m.vx + Math.sin(ts * 0.0006 + m.phase) * 0.006) * dt;
        if (m.y > 1.02) { m.y = -0.02; m.x = Math.random(); }
        if (m.x < -0.02) m.x = 1.02;
        if (m.x > 1.02) m.x = -0.02;
        ctx.fillStyle = m.gold ? 'rgba(226, 185, 116, 0.48)' : 'rgba(243, 237, 226, 0.42)';
        ctx.beginPath();
        ctx.arc(m.x * w, m.y * h, m.r, 0, Math.PI * 2);
        ctx.fill();
      }
      global.requestAnimationFrame(frame);
    }
    global.requestAnimationFrame(frame);
  }

  /* =========================================================
     Workbench Ledger Sync
     ========================================================= */
  function syncWorkbenchUI(state) {
    latestWbState = state;
    const lvl = DATA.WONDERLAND_LEVELS[state.wonderlandLevel] || DATA.WONDERLAND_LEVELS[0];

    if ($('ledger-stage')) {
      $('ledger-stage').textContent = lvl.code + ' · ' + (lang === 'en' ? lvl.titleEn : lvl.titleZh);
    }
    if ($('ledger-discovered')) {
      $('ledger-discovered').textContent = String(state.discovered.size).padStart(2, '0') + ' / 37';
    }
    if ($('ledger-placed')) {
      $('ledger-placed').textContent = String(state.roomItems.size).padStart(2, '0');
    }

    const demoBtn = $('btn-demo');
    if (demoBtn) {
      demoBtn.classList.toggle('is-active', state.isDemo);
      if (state.isDemo) {
        demoBtn.textContent = (lang === 'en' ? 'Exit 30s Sandbox' : '退出 30s 演绎') + (state.demoStepLabel ? ' (' + state.demoStepLabel + ')' : '');
      } else {
        demoBtn.textContent = lang === 'en' ? '30s Guided Demo' : '30s 自动演绎';
      }
    }

    const oracleEl = $('oracle-whisper');
    if (oracleEl) {
      const hint = DATA.computeOracleHint(state.discovered, state.wonderlandLevel);
      if (hint.type === 'craft' && hint.recipe) {
        const r = hint.recipe;
        const target = DATA.ELEMENT_BY_ID[r.result];
        oracleEl.textContent = lang === 'en'
          ? 'Oracle — Fuse ' + elName(r.a) + ' + ' + elName(r.b) + ' → ' + elName(r.result) + ' (“' + target.summaryEn + '”)'
          : '神谕 —— 试着让「' + elName(r.a) + '」与「' + elName(r.b) + '」相融可得「' + elName(r.result) + '」：' + target.summaryZh;
      } else {
        oracleEl.textContent = lang === 'en'
          ? 'Oracle — All 37 holiday elements & 6 Wonderland milestones awakened! Click any floor pet to toss it.'
          : '神谕 —— 三十七种圣诞物象与六级全屋奇境均已点亮！点击地板上的小伙伴可随手抛飞。';
      }
    }

    const beadsEl = $('wb-beads');
    if (beadsEl) {
      const ids = Array.from(state.discovered);
      let html = '';
      for (let i = 0; i < ids.length; i++) {
        const el = DATA.ELEMENT_BY_ID[ids[i]];
        if (!el) continue;
        html += '<button type="button" class="bead-item" data-spawn="' + el.id + '" title="'
          + escapeHtml(lang === 'en' ? 'Summon ' + el.nameEn + ' onto Holly Ring' : '取一枚「' + el.nameZh + '」放上冬青星环') + '">'
          + '<span class="bead-dot" style="' + orbCss(el) + '"></span>'
          + '<span>' + escapeHtml(lang === 'en' ? el.nameEn : el.nameZh) + '</span>'
          + '</button>';
      }
      beadsEl.innerHTML = html;
    }
  }

  /* =========================================================
     Sticky 6-Act Theater & 4-Room Contact Sheet
     ========================================================= */
  function initTheaterDOM() {
    const ticksEl = $('theater-ticks');
    if (ticksEl) {
      ticksEl.innerHTML = DATA.THEATER_CHAPTERS.map(function (ch, idx) {
        return '<button type="button" class="theater-tick' + (idx === 0 ? ' is-active' : '') + '" data-theater-jump="' + idx + '">' + ch.roman + '</button>';
      }).join('');
    }
    applyTheaterChapter(0);
  }

  function applyTheaterChapter(idx) {
    activeTheaterIdx = idx;
    const ch = DATA.THEATER_CHAPTERS[idx] || DATA.THEATER_CHAPTERS[0];
    if ($('theater-numeral')) $('theater-numeral').textContent = ch.numeral;
    if ($('theater-title')) $('theater-title').textContent = lang === 'en' ? ch.titleEn : ch.titleZh;
    if ($('theater-desc')) $('theater-desc').textContent = lang === 'en' ? ch.descEn : ch.descZh;
    if ($('theater-spec')) $('theater-spec').textContent = lang === 'en' ? ch.specEn : ch.specZh;
    if ($('theater-plate-label')) $('theater-plate-label').textContent = lang === 'en' ? ch.plateLabelEn : ch.plateLabelZh;

    const ticks = document.querySelectorAll('.theater-tick');
    for (let i = 0; i < ticks.length; i++) {
      ticks[i].classList.toggle('is-active', i === idx);
    }
  }

  function renderRoomsAndCinema() {
    const strip = $('room-strip');
    if (strip) {
      strip.innerHTML = DATA.ROOM_GALLERY.map(function (rm, idx) {
        return '<button type="button" class="room-plate-btn" data-room-open="' + idx + '">'
          + '<div class="room-plate-imgwrap"><img src="' + rm.src + '" alt="' + escapeHtml(lang === 'en' ? rm.titleEn : rm.titleZh) + '" loading="lazy"></div>'
          + '<div class="room-plate-head"><strong>' + escapeHtml(lang === 'en' ? rm.titleEn : rm.titleZh) + '</strong><span>' + rm.planes + '</span></div>'
          + '<p class="room-plate-desc">' + escapeHtml(lang === 'en' ? rm.noteEn : rm.noteZh) + '</p>'
          + '</button>';
      }).join('');
    }

    const actsStrip = $('trailer-acts-strip');
    if (actsStrip) {
      actsStrip.innerHTML = DATA.TRAILER_ACTS.map(function (act) {
        const parts = act.time.split(':');
        const sec = parseFloat(parts[0]) * 60 + parseFloat(parts[1]);
        return '<button type="button" class="trailer-act-btn" data-open-reel="store_v8" data-seek="' + sec + '">'
          + '<span class="trailer-act-time">' + act.time + '</span>'
          + '<span class="trailer-act-name">' + escapeHtml(lang === 'en' ? act.en : act.zh) + '</span>'
          + '</button>';
      }).join('');
    }

    const compEl = $('companion-reels');
    if (compEl) {
      const companions = DATA.CINEMA_REELS.slice(1);
      compEl.innerHTML = companions.map(function (r) {
        return '<article class="reel-entry">'
          + '<button type="button" class="reel-thumb" data-open-reel="' + r.id + '" aria-label="Play ' + escapeHtml(r.titleEn) + '">'
          + '<img src="' + r.poster + '" alt="' + escapeHtml(lang === 'en' ? r.titleEn : r.titleZh) + '" loading="lazy">'
          + '<span class="reel-play-badge">▶ ' + r.duration + ' · 1080P60</span>'
          + '</button>'
          + '<div class="reel-meta"><span>' + r.num + ' · ' + r.spec + '</span><span>' + r.sizeLabel + '</span></div>'
          + '<h3 class="reel-title">' + escapeHtml(lang === 'en' ? r.titleEn : r.titleZh) + '</h3>'
          + '<p class="reel-desc">' + escapeHtml(lang === 'en' ? r.descEn : r.descZh) + '</p>'
          + '</article>';
      }).join('');
    }
  }

  /* =========================================================
     60fps Scrollytelling & Seamless 3-Atmosphere Engine
     ========================================================= */
  function computeScrollScene(y) {
    const vh = Math.max(global.innerHeight, 1);
    const docH = Math.max(document.documentElement.scrollHeight - vh, 1);
    const pageProgress = clamp(y / docH, 0, 1);
    const rootStyle = document.documentElement.style;

    // 1. Opening Hearth Night -> Birch Linen Parchment
    const prologueEl = $('prologue');
    const benchEl = $('workbench');
    let dawnMix = 1;
    if (prologueEl) {
      const pH = Math.max(prologueEl.offsetHeight, 1);
      const p = clamp(y / pH, 0, 1);
      rootStyle.setProperty('--hero-drift', (p * 30).toFixed(1) + 'px');
      rootStyle.setProperty('--hero-fade', (1 - smoothstep(0.32, 0.92, p)).toFixed(3));
      const dawnStart = pH * 0.20;
      const dawnEnd = benchEl ? Math.max(benchEl.offsetTop - vh * 0.20, dawnStart + 140) : pH * 0.85;
      dawnMix = smoothstep(dawnStart, dawnEnd, y);
    }

    // 2. Sticky 6-Plate Spatial Theater Cross-Dissolve & Linen -> Deep Spruce Melt
    const theaterEl = $('theater');
    let nightMix = 0;
    const isMobileStack = global.innerWidth <= 720;

    if (theaterEl) {
      const rectTop = theaterEl.offsetTop;
      const span = Math.max(theaterEl.offsetHeight - vh, 1);
      const tp = clamp((y - rectTop) / span, 0, 1);

      if (y < rectTop) {
        nightMix = 0;
      } else if (y > rectTop + span) {
        nightMix = 1;
      } else {
        nightMix = smoothstep(0.18, 0.78, tp);
      }

      if (!isMobileStack) {
        const plates = document.querySelectorAll('.theater-plate');
        const count = DATA.THEATER_CHAPTERS.length;
        const scaled = tp * (count - 1);
        const nearestIdx = clamp(Math.round(scaled), 0, count - 1);

        for (let i = 0; i < plates.length; i++) {
          const dist = Math.abs(scaled - i);
          const alpha = clamp(1 - dist, 0, 1);
          const smoothA = alpha * alpha * (3 - 2 * alpha);
          const kbScale = lerp(1.04, 1.0, smoothA);
          plates[i].style.opacity = smoothA.toFixed(3);
          plates[i].style.transform = 'scale(' + kbScale.toFixed(4) + ')';
        }
        if (nearestIdx !== activeTheaterIdx) {
          applyTheaterChapter(nearestIdx);
        }
      }
    }

    // 3. Apply Smooth CSS Variables
    const pal = dawnMix < 0.999 && nightMix === 0
      ? sampleStops(OPENING_STOPS, dawnMix)
      : sampleStops(NIGHT_STOPS, nightMix);
    const effectiveDarkness = Math.max(1 - dawnMix, nightMix);

    rootStyle.setProperty('--bg', 'rgb(' + pal.bg.join(',') + ')');
    rootStyle.setProperty('--ink', 'rgb(' + pal.ink.join(',') + ')');
    rootStyle.setProperty('--chrome-ink', 'rgb(' + pal.ink.join(',') + ')');
    rootStyle.setProperty('--muted', 'rgba(' + pal.ink.join(',') + ',' + pal.inkAlpha.toFixed(2) + ')');
    rootStyle.setProperty('--hairline', 'rgba(' + pal.ink.join(',') + ',' + pal.lineAlpha.toFixed(2) + ')');
    rootStyle.setProperty('--accent', 'rgb(' + pal.accent.join(',') + ')');
    rootStyle.setProperty('--drawer-bg', 'rgb(' + pal.drawer.join(',') + ')');
    rootStyle.setProperty('--snow-opacity', (effectiveDarkness * 0.65).toFixed(2));

    if (wb) wb.setNightMix(effectiveDarkness);

    if ($('corner-progress')) {
      $('corner-progress').textContent = String(Math.round(pageProgress * 100)).padStart(2, '0') + '%';
    }
    if ($('corner-chapter')) {
      let zh = 'I · 炉火序幕', en = 'I · HEARTH PROLOGUE';
      if (pageProgress > 0.88) { zh = 'VI · 作品集终幕'; en = 'VI · PORTFOLIO FINALE'; }
      else if (pageProgress > 0.72) { zh = 'V · 冬夜物象录'; en = 'V · HOLIDAY CODEX'; }
      else if (pageProgress > 0.56) { zh = 'IV · 三联放映室'; en = 'IV · TRIPLE CINEMA'; }
      else if (pageProgress > 0.25) { zh = 'III · 空间实景剧场'; en = 'III · SPATIAL THEATER'; }
      else if (pageProgress > 0.11) { zh = 'II · 冬青星环炼金'; en = 'II · HOLLY ALCHEMY'; }
      $('corner-chapter').textContent = lang === 'en' ? en : zh;
    }
  }

  function startScrollEngine() {
    targetScrollY = global.scrollY || global.pageYOffset || 0;
    curScrollY = targetScrollY;
    computeScrollScene(curScrollY);

    global.addEventListener('scroll', function () {
      targetScrollY = global.scrollY || global.pageYOffset || 0;
      if (Math.abs(targetScrollY - curScrollY) > global.innerHeight * 0.45) {
        curScrollY = lerp(curScrollY, targetScrollY, 0.82);
      }
    }, { passive: true });

    global.addEventListener('resize', function () {
      targetScrollY = global.scrollY || global.pageYOffset || 0;
      curScrollY = targetScrollY;
      computeScrollScene(curScrollY);
      if (wb) wb.resize();
    });

    function tick() {
      const diff = targetScrollY - curScrollY;
      if (Math.abs(diff) > 0.15) {
        curScrollY += diff * 0.24;
        computeScrollScene(curScrollY);
      } else if (curScrollY !== targetScrollY) {
        curScrollY = targetScrollY;
        computeScrollScene(curScrollY);
      }
      global.requestAnimationFrame(tick);
    }
    global.requestAnimationFrame(tick);
  }

  /* =========================================================
     37-Element & 56-Recipe Typographic Codex
     ========================================================= */
  function renderCodexTabs() {
    const wrap = $('codex-tabs');
    if (!wrap) return;
    wrap.innerHTML = DATA.CATEGORIES.map(function (cat) {
      const count = cat.id === 'all'
        ? DATA.ELEMENTS.length
        : DATA.ELEMENTS.filter(function (e) { return e.category === cat.id; }).length;
      return '<button type="button" class="codex-tab' + (activeCodexCategory === cat.id ? ' is-active' : '') + '" data-cat="' + cat.id + '">'
        + escapeHtml(lang === 'en' ? cat.en : cat.zh) + ' ' + String(count).padStart(2, '0')
        + '</button>';
    }).join('');
  }

  function renderCodexLedger() {
    const ledger = $('codex-ledger');
    if (!ledger) return;
    const q = codexQuery.trim().toLowerCase();
    const list = DATA.ELEMENTS.filter(function (el) {
      if (activeCodexCategory !== 'all' && el.category !== activeCodexCategory) return false;
      if (!q) return true;
      const role = DATA.ROLE_LABELS[el.spatialRole];
      const hay = [el.id, el.nameZh, el.nameEn, el.summaryZh, el.summaryEn, el.spatialRole, role ? role.zh + ' ' + role.en : ''].join(' ').toLowerCase();
      return hay.indexOf(q) !== -1;
    });

    if (list.length === 0) {
      ledger.innerHTML = '<p style="color:var(--muted);font-size:14px;">' + (lang === 'en' ? 'No matching holiday elements.' : '未找到匹配的圣诞元素。') + '</p>';
      return;
    }
    if (!list.some(function (e) { return e.id === selectedCodexId; })) {
      selectedCodexId = list[0].id;
    }

    ledger.innerHTML = list.map(function (el) {
      return '<button type="button" class="codex-row' + (el.id === selectedCodexId ? ' is-selected' : '') + '" data-el="' + el.id + '" role="option" aria-selected="' + (el.id === selectedCodexId) + '">'
        + '<span class="codex-row-left">'
        + '<span class="codex-idx">' + String(el.index).padStart(2, '0') + '</span>'
        + '<span class="bead-dot" style="' + orbCss(el) + '"></span>'
        + '<span class="codex-name">' + escapeHtml(lang === 'en' ? el.nameEn : el.nameZh) + '</span>'
        + '</span>'
        + '<span class="codex-en">' + escapeHtml(lang === 'en' ? el.nameZh : el.nameEn) + '</span>'
        + '</button>';
    }).join('');
    renderSpecimenNote();
  }

  function renderSpecimenNote() {
    const note = $('specimen-note');
    const el = DATA.ELEMENT_BY_ID[selectedCodexId];
    if (!note || !el) return;

    const roleInfo = DATA.ROLE_LABELS[el.spatialRole] || { zh: el.spatialRole, en: el.spatialRole };
    const howTo = DATA.RECIPES_BY_RESULT[el.id] || [];
    const uses = DATA.USES_BY_ID[el.id] || [];

    let html = '<div class="specimen-header">'
      + '<div class="specimen-orb" style="' + orbCss(el) + '"></div>'
      + '<div><div class="specimen-sub">NO. ' + String(el.index).padStart(2, '0') + ' · ' + escapeHtml(el.nameEn.toUpperCase()) + '</div>'
      + '<h3 class="specimen-title">' + escapeHtml(lang === 'en' ? el.nameEn : el.nameZh) + '</h3></div>'
      + '</div>'
      + '<div class="specimen-role">' + escapeHtml(lang === 'en' ? roleInfo.en : roleInfo.zh) + '</div>'
      + '<p class="specimen-desc">' + escapeHtml(lang === 'en' ? el.summaryEn : el.summaryZh) + '</p>';

    if (howTo.length > 0) {
      html += '<div class="specimen-group-label">' + (lang === 'en' ? 'SYNTHESIS PATHWAYS' : '合成配方') + '</div>'
        + '<div class="recipe-line-list">'
        + howTo.map(function (r) {
          return '<div class="recipe-line">'
            + '<button type="button" class="recipe-line-btn" data-try-a="' + r.a + '" data-try-b="' + r.b + '">'
            + escapeHtml(elName(r.a) + ' + ' + elName(r.b) + ' → ' + elName(r.result))
            + '</button>'
            + '<span class="recipe-tag">' + (r.isPrimary ? (lang === 'en' ? 'PRIMARY' : '主配方') : (lang === 'en' ? 'ALT' : '副配方')) + '</span>'
            + '</div>';
        }).join('')
        + '</div>';

      const first = howTo[0];
      html += '<div style="margin-top:16px;"><button type="button" class="hairline-link" data-try-a="' + first.a + '" data-try-b="' + first.b + '">'
        + (lang === 'en' ? 'Test on Holly Ring ↑' : '在冬青星环试配此配方 ↑')
        + '</button></div>';
    } else {
      html += '<div class="specimen-group-label">' + (lang === 'en' ? 'PRIMORDIAL ELEMENT' : '初始基础元素') + '</div>'
        + '<p class="specimen-desc" style="margin-bottom:0;">' + (lang === 'en' ? 'Always present on the brass holly ring at startup.' : '开箱即常驻冬青星环，无需前置合成。') + '</p>';
    }

    if (uses.length > 0) {
      html += '<div class="specimen-group-label">' + (lang === 'en' ? 'USED TO CRAFT (' + uses.length + ')' : '可继续合成（' + uses.length + ' 条）') + '</div>'
        + '<div class="recipe-line-list">'
        + uses.slice(0, 6).map(function (r) {
          const other = r.a === el.id ? r.b : r.a;
          return '<div class="recipe-line">'
            + '<button type="button" class="recipe-line-btn" data-jump-el="' + r.result + '">'
            + escapeHtml('+ ' + elName(other) + ' → ' + elName(r.result))
            + '</button>'
            + '<span class="recipe-tag">↗</span>'
            + '</div>';
        }).join('')
        + '</div>';
    }

    note.innerHTML = html;
  }

  /* =========================================================
     Modals: Lightbox & Triple-Reel Screening Cinema
     ========================================================= */
  function openLightbox(items, idx) {
    lightboxItems = items;
    lightboxIndex = clamp(idx, 0, items.length - 1);
    renderLightbox();
    $('lightbox-modal').classList.add('is-open');
  }

  function renderLightbox() {
    const item = lightboxItems[lightboxIndex];
    if (!item) return;
    $('lightbox-img').src = item.src;
    $('lightbox-img').alt = lang === 'en' ? item.titleEn : item.titleZh;
    $('lightbox-title').textContent = (lang === 'en' ? item.titleEn : item.titleZh) + '  (' + (lightboxIndex + 1) + '/' + lightboxItems.length + ')';
    $('lightbox-caption').textContent = lang === 'en' ? (item.descEn || item.noteEn || '') : (item.descZh || item.noteZh || '');
  }

  function closeLightbox() {
    $('lightbox-modal').classList.remove('is-open');
  }

  function openReelModal(reelId, seekSec) {
    const reel = DATA.CINEMA_REELS.find(function (r) { return r.id === reelId; }) || DATA.CINEMA_REELS[0];
    const video = $('promo-video');
    $('video-modal-title').textContent = (lang === 'en' ? reel.titleEn : reel.titleZh) + ' · ' + reel.duration;
    $('video-modal-spec').textContent = reel.spec + ' · ' + reel.sizeLabel;
    $('video-modal-download').href = reel.videoSrc;

    if (video.getAttribute('data-current-src') !== reel.videoSrc) {
      video.poster = reel.posterStill;
      video.src = reel.videoSrc;
      video.setAttribute('data-current-src', reel.videoSrc);
      video.load();
    }

    $('video-modal').classList.add('is-open');

    const startPlayback = function () {
      if (typeof seekSec === 'number' && !isNaN(seekSec) && seekSec > 0) {
        try { video.currentTime = seekSec; } catch (_) {}
      }
      video.play().catch(function () {});
    };

    if (video.readyState >= 1) {
      startPlayback();
    } else {
      video.addEventListener('loadedmetadata', startPlayback, { once: true });
    }
  }

  function closeVideoModal() {
    const video = $('promo-video');
    if (video) video.pause();
    $('video-modal').classList.remove('is-open');
  }

  /* =========================================================
     Bilingual ZH/EN Switching
     ========================================================= */
  function applyLanguage() {
    document.documentElement.lang = lang === 'en' ? 'en' : 'zh-CN';
    const langBtn = $('btn-lang');
    if (langBtn) langBtn.textContent = lang === 'en' ? '中文' : 'EN';

    const nodes = document.querySelectorAll('[data-zh][data-en]');
    for (let i = 0; i < nodes.length; i++) {
      nodes[i].textContent = lang === 'en' ? nodes[i].getAttribute('data-en') : nodes[i].getAttribute('data-zh');
    }

    const search = $('codex-search');
    if (search) {
      search.placeholder = lang === 'en'
        ? 'Search 37 elements, roles, or recipes (e.g. Arctic Fox / Santa Hat / Fireplace)...'
        : '检索三十七元素、英文名或空间角色（如 雪狐 / 圣诞绒帽 / Fireplace）…';
    }

    const soundBtn = $('btn-sound');
    if (soundBtn && audio) {
      soundBtn.textContent = audio.isEnabled()
        ? (lang === 'en' ? 'Sound On' : '声音已开')
        : (lang === 'en' ? 'Enable Sound' : '开启声音');
    }

    if (wb) wb.setLang(lang);
    if (latestWbState) syncWorkbenchUI(latestWbState);
    applyTheaterChapter(activeTheaterIdx);
    renderRoomsAndCinema();
    renderCodexTabs();
    renderCodexLedger();
    computeScrollScene(curScrollY);
  }

  /* =========================================================
     Bootstrap & Event Delegation
     ========================================================= */
  function init() {
    audio = new global.WinterAudio();
    wb = new global.HolidayWorkbench($('workbench-canvas'), audio, {
      onStateChange: syncWorkbenchUI
    });

    initTheaterDOM();
    renderRoomsAndCinema();
    renderCodexTabs();
    renderCodexLedger();
    startAmbientSnow();
    startScrollEngine();

    // Drawer open/close
    const openDrawer = () => {
      $('index-backdrop').classList.add('is-open');
      $('index-drawer').classList.add('is-open');
    };
    const closeDrawer = () => {
      $('index-backdrop').classList.remove('is-open');
      $('index-drawer').classList.remove('is-open');
    };
    $('btn-index-open').addEventListener('click', openDrawer);
    $('btn-index-close').addEventListener('click', closeDrawer);
    $('index-backdrop').addEventListener('click', closeDrawer);

    // Language toggle
    $('btn-lang').addEventListener('click', function () {
      lang = lang === 'zh' ? 'en' : 'zh';
      applyLanguage();
    });

    // Workbench controls
    $('btn-demo').addEventListener('click', function () { wb.startDemo(); });
    $('btn-oracle-run').addEventListener('click', function () { wb.applyOracleStep(); });
    $('btn-dressup').addEventListener('click', function () { wb.dressUpRoom(); });
    $('btn-toss').addEventListener('click', function () { wb.tossRandomCreature(); });
    $('btn-reset').addEventListener('click', function () { wb.resetProgress(); });
    $('btn-sound').addEventListener('click', function () {
      audio.setEnabled(!audio.isEnabled());
      this.classList.toggle('is-active', audio.isEnabled());
      this.textContent = audio.isEnabled()
        ? (lang === 'en' ? 'Sound On' : '声音已开')
        : (lang === 'en' ? 'Enable Sound' : '开启声音');
    });

    // Theater viewport click -> open Lightbox
    const tvp = $('theater-viewport');
    if (tvp) {
      tvp.addEventListener('click', function () {
        openLightbox(DATA.THEATER_CHAPTERS, activeTheaterIdx);
      });
    }

    // Lightbox & Video modal controls
    $('lightbox-close').addEventListener('click', closeLightbox);
    $('lightbox-prev').addEventListener('click', function () {
      lightboxIndex = (lightboxIndex - 1 + lightboxItems.length) % lightboxItems.length;
      renderLightbox();
    });
    $('lightbox-next').addEventListener('click', function () {
      lightboxIndex = (lightboxIndex + 1) % lightboxItems.length;
      renderLightbox();
    });
    $('lightbox-modal').addEventListener('click', function (e) {
      if (e.target === this) closeLightbox();
    });

    $('video-close').addEventListener('click', closeVideoModal);
    $('video-modal').addEventListener('click', function (e) {
      if (e.target === this) closeVideoModal();
    });

    // Codex search
    $('codex-search').addEventListener('input', function () {
      codexQuery = this.value;
      renderCodexLedger();
    });

    // Global delegated clicks
    document.addEventListener('click', function (e) {
      const target = e.target;

      const drawerClose = target.closest('[data-drawer-close]');
      if (drawerClose) closeDrawer();

      const quickBtn = target.closest('[data-quick-a]');
      if (quickBtn) {
        wb.triggerQuickRecipe(quickBtn.getAttribute('data-quick-a'), quickBtn.getAttribute('data-quick-b'));
        return;
      }

      const spawnBtn = target.closest('[data-spawn]');
      if (spawnBtn) {
        wb.spawnElement(spawnBtn.getAttribute('data-spawn'));
        return;
      }

      const tickBtn = target.closest('[data-theater-jump]');
      if (tickBtn) {
        const idx = parseInt(tickBtn.getAttribute('data-theater-jump'), 10);
        if (global.innerWidth <= 720) {
          applyTheaterChapter(idx);
          const plates = document.querySelectorAll('.theater-plate');
          for (let i = 0; i < plates.length; i++) plates[i].style.opacity = i === idx ? '1' : '0';
        } else {
          const theaterEl = $('theater');
          const span = Math.max(theaterEl.offsetHeight - global.innerHeight, 1);
          const targetY = theaterEl.offsetTop + (idx / (DATA.THEATER_CHAPTERS.length - 1)) * span;
          global.scrollTo({ top: targetY, behavior: 'smooth' });
        }
        return;
      }

      const roomBtn = target.closest('[data-room-open]');
      if (roomBtn) {
        openLightbox(DATA.ROOM_GALLERY, parseInt(roomBtn.getAttribute('data-room-open'), 10));
        return;
      }

      const reelBtn = target.closest('[data-open-reel]');
      if (reelBtn) {
        closeDrawer();
        const seekAttr = reelBtn.getAttribute('data-seek');
        openReelModal(reelBtn.getAttribute('data-open-reel'), seekAttr ? parseFloat(seekAttr) : 0);
        return;
      }

      const catBtn = target.closest('[data-cat]');
      if (catBtn) {
        activeCodexCategory = catBtn.getAttribute('data-cat');
        renderCodexTabs();
        renderCodexLedger();
        return;
      }

      const elBtn = target.closest('[data-el]');
      if (elBtn) {
        selectedCodexId = elBtn.getAttribute('data-el');
        renderCodexLedger();
        return;
      }

      const jumpEl = target.closest('[data-jump-el]');
      if (jumpEl) {
        selectedCodexId = jumpEl.getAttribute('data-jump-el');
        activeCodexCategory = 'all';
        codexQuery = '';
        if ($('codex-search')) $('codex-search').value = '';
        renderCodexTabs();
        renderCodexLedger();
        return;
      }

      const tryBtn = target.closest('[data-try-a]');
      if (tryBtn) {
        const a = tryBtn.getAttribute('data-try-a');
        const b = tryBtn.getAttribute('data-try-b');
        $('workbench').scrollIntoView({ behavior: 'smooth' });
        global.setTimeout(function () { wb.triggerQuickRecipe(a, b); }, 550);
      }
    });

    // ESC keyboard handling
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Escape') {
        closeDrawer();
        closeLightbox();
        closeVideoModal();
      } else if ($('lightbox-modal').classList.contains('is-open')) {
        if (e.key === 'ArrowLeft') {
          lightboxIndex = (lightboxIndex - 1 + lightboxItems.length) % lightboxItems.length;
          renderLightbox();
        } else if (e.key === 'ArrowRight') {
          lightboxIndex = (lightboxIndex + 1) % lightboxItems.length;
          renderLightbox();
        }
      }
    });
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})(window);
