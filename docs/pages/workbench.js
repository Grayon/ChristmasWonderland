/* Christmas Wonderland — Tactile Frameless Nordic Living Room Diorama & Brass Holly Alchemy Ring
   Supports all 37 elements, 56 recipes, 6 Wonderland levels, creature parabolic toss, and V6 hat/stocking dress-up */
(function (global) {
  'use strict';

  const DATA = global.CHRISTMAS_DATA;

  function clamp(v, lo, hi) { return v < lo ? lo : v > hi ? hi : v; }
  function lerp(a, b, t) { return a + (b - a) * t; }
  function hexToRgb(hex) {
    const h = (hex || '#D4AB6A').replace('#', '');
    const n = parseInt(h, 16);
    return { r: (n >> 16) & 255, g: (n >> 8) & 255, b: n & 255 };
  }
  function rgba(hex, a) {
    const c = hexToRgb(hex);
    return 'rgba(' + c.r + ',' + c.g + ',' + c.b + ',' + a + ')';
  }

  function HolidayWorkbench(canvas, audio, callbacks) {
    this.canvas = canvas;
    this.ctx = canvas.getContext('2d');
    this.audio = audio;
    this.cb = callbacks || {};
    this.lang = 'zh';
    this.nightMix = 0;

    this.width = 1080;
    this.height = 560;
    this.dpr = Math.min(global.devicePixelRatio || 1, 2);

    this.discovered = new Set(DATA.BASE_IDS);
    this.roomItems = new Set(); // Placed spatial props, landmarks, wall decor, atmospheres
    this.creatures = [];        // Live patrolling & tossable creatures on the floor
    this.dressedFireplace = false;
    this.dressedTree = false;
    this.wonderlandLevel = 0;

    this.orbs = [];
    this.nextOrbUid = 1;
    this.selectedOrbId = null;
    this.hoverOrbId = null;
    this.hoverCreature = null;
    this.dragging = null;       // { kind: 'orb' | 'creature', ... }

    this.flights = [];
    this.particles = [];
    this.shockwaves = [];
    this.snowflakes = [];
    this.whisperCaption = null;

    this.isDemo = false;
    this.savedSession = null;
    this.demoTimers = [];
    this.demoStepLabel = '';

    this.time = 0;
    this.lastTs = 0;
    this.sleighPhase = 0;

    this._initSnowflakes();
    this._bindEvents();
    this.resize();
    this.spawnInitialOrbs();
    this._emitState();
    this._draw();
    this._loop = this._loop.bind(this);
    this.rafId = global.requestAnimationFrame(this._loop);
  }

  HolidayWorkbench.prototype._initSnowflakes = function () {
    this.snowflakes = [];
    for (let i = 0; i < 68; i++) {
      this.snowflakes.push({
        x: Math.random(),
        y: Math.random(),
        r: 1.4 + Math.random() * 2.8,
        vx: (Math.random() - 0.5) * 0.018,
        vy: 0.025 + Math.random() * 0.042,
        phase: Math.random() * Math.PI * 2,
        isStar: Math.random() < 0.35
      });
    }
  };

  HolidayWorkbench.prototype.setNightMix = function (mix) {
    this.nightMix = clamp(mix, 0, 1);
  };

  HolidayWorkbench.prototype.setLang = function (lang) {
    this.lang = lang;
    this._emitState();
  };

  HolidayWorkbench.prototype.elName = function (id) {
    const el = DATA.ELEMENT_BY_ID[id];
    if (!el) return id;
    return this.lang === 'en' ? el.nameEn : el.nameZh;
  };

  HolidayWorkbench.prototype.resize = function () {
    const rect = this.canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    this.width = rect.width;
    this.height = rect.height;
    this.dpr = Math.min(global.devicePixelRatio || 1, 2);
    this.canvas.width = Math.round(this.width * this.dpr);
    this.canvas.height = Math.round(this.height * this.dpr);
    this._updateSlotPositions();
  };

  HolidayWorkbench.prototype._getLayout = function () {
    const w = this.width;
    const h = this.height;
    const compact = w < 600;
    const roomTop = compact ? 16 : 20;
    const floorY = h * (compact ? 0.54 : 0.57);
    const ringCx = w * 0.5;
    const ringCy = h * (compact ? 0.78 : 0.79);
    const ringRx = clamp(w * (compact ? 0.42 : 0.34), 120, 345);
    const ringRy = clamp(ringRx * (compact ? 0.25 : 0.21), 36, 72);
    const orbRadius = clamp(w * 0.023, 18, 24);
    return {
      w: w, h: h, compact: compact,
      roomTop: roomTop, floorY: floorY,
      roomLeft: w * 0.05, roomRight: w * 0.95,
      ringCx: ringCx, ringCy: ringCy, ringRx: ringRx, ringRy: ringRy,
      orbRadius: orbRadius
    };
  };

  HolidayWorkbench.prototype._slotPosition = function (slotIndex) {
    const L = this._getLayout();
    const count = 8;
    const order = [3, 4, 2, 5, 1, 6, 0, 7];
    const posIdx = order[slotIndex % count];
    const t = posIdx / (count - 1);
    const angle = lerp(Math.PI * 0.90, Math.PI * 0.10, t);
    return {
      x: L.ringCx + Math.cos(angle) * L.ringRx * 1.02,
      y: clamp(L.ringCy + Math.sin(angle) * L.ringRy * 1.08, L.floorY + 34, L.h - L.orbRadius - 26)
    };
  };

  HolidayWorkbench.prototype._updateSlotPositions = function () {
    for (let i = 0; i < this.orbs.length; i++) {
      const orb = this.orbs[i];
      const pos = this._slotPosition(orb.slot);
      orb.homeX = pos.x;
      orb.homeY = pos.y;
      if (!this.dragging || this.dragging.orb !== orb) {
        if (!orb.returning) {
          orb.x = pos.x;
          orb.y = pos.y;
        }
      }
    }
  };

  HolidayWorkbench.prototype._firstFreeSlot = function () {
    const used = new Set();
    for (let i = 0; i < this.orbs.length; i++) used.add(this.orbs[i].slot);
    for (let s = 0; s < 8; s++) {
      if (!used.has(s)) return s;
    }
    return -1;
  };

  HolidayWorkbench.prototype.spawnInitialOrbs = function () {
    this.orbs = [];
    this.selectedOrbId = null;
    for (let i = 0; i < DATA.BASE_IDS.length; i++) {
      const orb = this._createOrb(DATA.BASE_IDS[i], true);
      if (orb) orb.scale = 1.0;
    }
  };

  HolidayWorkbench.prototype._createOrb = function (elementId, silent) {
    if (this.orbs.length >= 8) {
      // Smart eviction: prefer removing non-base duplicates first
      const evictIdx = this.orbs.findIndex(function (o) {
        return !o.locked && DATA.BASE_IDS.indexOf(o.elementId) === -1;
      });
      if (evictIdx >= 0) {
        this.orbs.splice(evictIdx, 1);
      } else {
        return null;
      }
    }
    const slot = this._firstFreeSlot();
    if (slot < 0) return null;
    const pos = this._slotPosition(slot);
    const orb = {
      uid: 'orb_' + (this.nextOrbUid++),
      elementId: elementId,
      slot: slot,
      homeX: pos.x,
      homeY: pos.y,
      x: pos.x,
      y: pos.y,
      scale: 0.2,
      phase: Math.random() * Math.PI * 2,
      returning: false,
      shake: 0,
      locked: false
    };
    this.orbs.push(orb);
    if (!silent) {
      this.audio.spawn();
      const el = DATA.ELEMENT_BY_ID[elementId];
      if (el) this._burstParticles(pos.x, pos.y, el.primaryColor, 10, 56);
    }
    return orb;
  };

  HolidayWorkbench.prototype.spawnElement = function (elementId) {
    if (this.isDemo) return null;
    if (!this.discovered.has(elementId)) return null;
    const orb = this._createOrb(elementId, false);
    if (orb) {
      this.selectedOrbId = orb.uid;
      this._emitState();
    }
    return orb;
  };

  HolidayWorkbench.prototype._ensureCreature = function (elementId, silent) {
    for (let i = 0; i < this.creatures.length; i++) {
      if (this.creatures[i].elementId === elementId) return this.creatures[i];
    }
    const L = this._getLayout();
    const spawnU = 0.28 + Math.random() * 0.44;
    const c = {
      elementId: elementId,
      u: spawnU, // normalized horizontal position 0.16..0.84
      dir: Math.random() < 0.5 ? 1 : -1,
      speed: 0.032 + Math.random() * 0.025,
      phase: Math.random() * Math.PI * 2,
      hasHat: false,
      // Airborne parabolic toss physics
      airborne: false,
      px: lerp(L.roomLeft, L.roomRight, spawnU),
      py: L.floorY,
      vx: 0,
      vy: 0,
      squash: 0,
      hopTimer: 0
    };
    this.creatures.push(c);
    if (!silent) {
      const cx = lerp(L.roomLeft, L.roomRight, c.u);
      this._addShockwave(cx, L.floorY - 12, '#D4AB6A', 46);
      this._burstParticles(cx, L.floorY - 18, DATA.ELEMENT_BY_ID[elementId].primaryColor, 14, 72);
    }
    return c;
  };

  HolidayWorkbench.prototype._placeInRoom = function (elementId, silent) {
    const el = DATA.ELEMENT_BY_ID[elementId];
    if (!el) return;
    if (el.spatialRole === 'INGREDIENT') return;

    this.roomItems.add(elementId);
    const L = this._getLayout();

    if (el.spatialRole === 'FLOOR_CREATURE') {
      this._ensureCreature(elementId, silent);
    } else if (el.spatialRole === 'FLOOR_LANDMARK') {
      let tx = L.w * 0.5, ty = L.floorY - 36;
      if (elementId === 'fireplace') { tx = L.w * 0.20; ty = L.floorY - 36; }
      else if (elementId === 'xmas_tree' || elementId === 'glowing_tree') { tx = L.w * 0.80; ty = L.floorY - 62; }
      else if (elementId === 'santa_sleigh') { tx = L.w * 0.64; ty = L.floorY - 22; }
      if (!silent) {
        this._addShockwave(tx, ty, el.primaryColor, 72);
        this._burstParticles(tx, ty, el.accentColor, 20, 96);
      }
    } else if (el.spatialRole === 'TABLE_PROP') {
      if (!silent) {
        this._addShockwave(L.w * 0.5, L.floorY - 58, el.primaryColor, 40);
        this._burstParticles(L.w * 0.5, L.floorY - 60, el.accentColor, 12, 62);
      }
    } else if (el.spatialRole === 'WALL_DECOR') {
      if (elementId === 'stockings' && this.roomItems.has('fireplace')) {
        this.dressedFireplace = true;
      }
      if (!silent) {
        this._addShockwave(L.w * 0.5, L.roomTop + 60, el.accentColor, 65);
        this._burstParticles(L.w * 0.5, L.roomTop + 60, el.primaryColor, 16, 84);
      }
    } else if (el.spatialRole === 'ROOM_ATMOSPHERE') {
      if (!silent) {
        this._addShockwave(L.w * 0.5, L.floorY * 0.5, el.primaryColor, L.w * 0.34);
        this._burstParticles(L.w * 0.5, L.floorY * 0.45, el.accentColor, 28, 130);
      }
    }
  };

  HolidayWorkbench.prototype.resetProgress = function () {
    if (this.isDemo) this.exitDemo();
    this.discovered = new Set(DATA.BASE_IDS);
    this.roomItems = new Set();
    this.creatures = [];
    this.dressedFireplace = false;
    this.dressedTree = false;
    this.wonderlandLevel = 0;
    this.flights = [];
    this.spawnInitialOrbs();
    this.showWhisper(this.lang === 'en' ? 'Cleared to quiet winter evening · 01/06' : '客厅归于初冬静谧，冬青星环已就位');
    this._emitState();
  };

  HolidayWorkbench.prototype.dressUpRoom = function (targetId, accId) {
    if (!targetId) {
      // Interactive button: ensure fireplace/creatures get dressed!
      if (this.creatures.length === 0) {
        this.discovered.add('arctic_fox');
        this._placeInRoom('arctic_fox', false);
      }
      this.discovered.add('santa_hat');
      this.roomItems.add('santa_hat');
      let dressedAny = false;
      const L = this._getLayout();
      for (let i = 0; i < this.creatures.length; i++) {
        if (!this.creatures[i].hasHat) {
          this.creatures[i].hasHat = true;
          this.creatures[i].hopTimer = 0.6;
          const cx = lerp(L.roomLeft, L.roomRight, this.creatures[i].u);
          this._addShockwave(cx, L.floorY - 42, '#E2B974', 34);
          this._burstParticles(cx, L.floorY - 42, '#D6243B', 12, 65);
          dressedAny = true;
        }
      }
      if (this.roomItems.has('fireplace') && !this.dressedFireplace) {
        this.discovered.add('stockings');
        this.roomItems.add('stockings');
        this.dressedFireplace = true;
        this._addShockwave(L.w * 0.20, L.floorY - 64, '#E2B974', 44);
        dressedAny = true;
      }
      if (this.roomItems.has('xmas_tree') || this.roomItems.has('glowing_tree')) {
        this.dressedTree = true;
      }
      this.audio.dressUp();
      this.showWhisper(
        this.lang === 'en'
          ? (dressedAny ? 'Santa hats bound to head joints & stockings hung on mantel!' : 'Everyone is already wearing festive hats!')
          : (dressedAny ? '已为小伙伴戴上圣诞绒帽并挂好炉边小袜！' : '客厅伙伴们都已戴好圣诞绒帽，点击它们试试抛飞！')
      );
      this._recomputeLevel(false);
      this._emitState();
      return;
    }

    // Targeted dress-up beat from DemoDirector
    const L = this._getLayout();
    if (targetId === 'fireplace') {
      this.dressedFireplace = true;
      this.roomItems.add('stockings');
      this._addShockwave(L.w * 0.20, L.floorY - 62, '#E2B974', 42);
      this._burstParticles(L.w * 0.20, L.floorY - 62, '#D6243B', 12, 60);
    } else {
      const c = this.creatures.find(function (x) { return x.elementId === targetId; });
      if (c) {
        c.hasHat = true;
        c.hopTimer = 0.65;
        const cx = lerp(L.roomLeft, L.roomRight, c.u);
        this._addShockwave(cx, L.floorY - 40, '#E2B974', 36);
        this._burstParticles(cx, L.floorY - 40, '#D6243B', 12, 62);
      }
    }
    this.audio.dressUp();
  };

  HolidayWorkbench.prototype.tossRandomCreature = function () {
    if (this.creatures.length === 0) {
      this.discovered.add('arctic_fox');
      this._placeInRoom('arctic_fox', false);
      this.creatures[0].hasHat = true;
      this._recomputeLevel(true);
    }
    const idx = Math.floor(Math.random() * this.creatures.length);
    this._launchCreatureToss(this.creatures[idx], (Math.random() < 0.5 ? -1 : 1) * (170 + Math.random() * 110), -(330 + Math.random() * 90));
    this._emitState();
  };

  HolidayWorkbench.prototype._launchCreatureToss = function (c, vx, vy) {
    const L = this._getLayout();
    c.airborne = true;
    c.px = lerp(L.roomLeft, L.roomRight, c.u);
    c.py = L.floorY - 6;
    c.vx = vx;
    c.vy = vy;
    c.squash = -0.22;
    this.audio.toss();
    this._burstParticles(c.px, c.py - 18, '#E2B974', 12, 72);
    this.showWhisper(
      this.lang === 'en'
        ? this.elName(c.elementId) + ' launched in a −9.8 m/s² parabolic arc!'
        : '甩手抛飞「' + this.elName(c.elementId) + '」— 空中扑腾与 Q 弹回弹！'
    );
  };

  HolidayWorkbench.prototype.triggerQuickRecipe = function (aId, bId) {
    if (this.isDemo) this.exitDemo();
    const rec = DATA.lookupRecipe(aId, bId);
    if (!rec) return;
    this.discovered.add(aId);
    this.discovered.add(bId);
    if (aId === 'glowing_tree') this._placeInRoom('glowing_tree', true);
    if (bId === 'santa_sleigh') this._placeInRoom('santa_sleigh', true);

    while (this.orbs.length > 6) {
      const idx = this.orbs.findIndex(function (o) { return !o.locked; });
      if (idx >= 0) this.orbs.splice(idx, 1); else break;
    }
    const orbA = this._createOrb(aId, true);
    const orbB = this._createOrb(bId, true);
    if (!orbA || !orbB) return;
    orbA.scale = 1.0;
    orbB.scale = 1.0;
    this._launchCombine(orbA, orbB);
  };

  HolidayWorkbench.prototype.applyOracleStep = function () {
    if (this.isDemo) return;
    const hint = DATA.computeOracleHint(this.discovered, this.wonderlandLevel);
    if (hint.type === 'craft' && hint.recipe) {
      const r = hint.recipe;
      let orbA = this.orbs.find(function (o) { return o.elementId === r.a && !o.locked; });
      let orbB = this.orbs.find(function (o) { return o.elementId === r.b && !o.locked && o !== orbA; });
      if (!orbA) {
        orbA = this._createOrb(r.a, true);
        if (orbA) orbA.scale = 1.0;
      }
      if (!orbB) {
        orbB = this._createOrb(r.b, true);
        if (orbB) orbB.scale = 1.0;
      }
      if (orbA && orbB) {
        this._launchCombine(orbA, orbB);
      }
    } else {
      this.showWhisper(this.lang === 'en' ? 'All 37 holiday elements awakened!' : '全部 37 种圣诞元素均已点亮！');
    }
  };

  HolidayWorkbench.prototype.startDemo = function () {
    if (this.isDemo) {
      this.exitDemo();
      return;
    }
    this.savedSession = {
      discovered: new Set(this.discovered),
      roomItems: new Set(this.roomItems),
      creatures: this.creatures.map(function (c) { return Object.assign({}, c); }),
      dressedFireplace: this.dressedFireplace,
      dressedTree: this.dressedTree,
      wonderlandLevel: this.wonderlandLevel,
      orbIds: this.orbs.map(function (o) { return o.elementId; })
    };
    this.isDemo = true;
    this.discovered = new Set(DATA.BASE_IDS);
    this.roomItems = new Set();
    this.creatures = [];
    this.dressedFireplace = false;
    this.dressedTree = false;
    this.wonderlandLevel = 0;
    this.flights = [];
    this.spawnInitialOrbs();

    const self = this;
    this.demoTimers = [];
    let t = 0;
    DATA.DEMO_SCRIPT.forEach(function (step, idx) {
      t += (step.kind === 'dress' ? 700 : 1020);
      const tid = global.setTimeout(function () {
        if (!self.isDemo) return;
        self.demoStepLabel = (idx + 1) + '/' + DATA.DEMO_SCRIPT.length;
        if (step.kind === 'dress') {
          self.dressUpRoom(step.target, step.accessory);
        } else {
          let orbA = self.orbs.find(function (o) { return o.elementId === step.a && !o.locked; });
          let orbB = self.orbs.find(function (o) { return o.elementId === step.b && !o.locked && o !== orbA; });
          if (!orbA) { orbA = self._createOrb(step.a, true); if (orbA) orbA.scale = 1.0; }
          if (!orbB) { orbB = self._createOrb(step.b, true); if (orbB) orbB.scale = 1.0; }
          if (orbA && orbB) self._launchCombine(orbA, orbB);
        }
        self._emitState();
      }, t);
      self.demoTimers.push(tid);
    });

    const endTid = global.setTimeout(function () {
      if (self.isDemo) {
        self.showWhisper(self.lang === 'en' ? 'Merry Christmas — Click Exit Sandbox to resume your room' : '圣诞奇迹已降临 · 点击按钮可退出独立沙盒恢复存档');
      }
    }, t + 1100);
    this.demoTimers.push(endTid);

    this.showWhisper(this.lang === 'en' ? '30s Guided Demo (25 Steps + 4 Dress-Up Beats)' : '30 秒独立沙盒自动演绎（25 步炼金 + 4 组装扮节拍）');
    this._emitState();
  };

  HolidayWorkbench.prototype.exitDemo = function () {
    if (!this.isDemo) return;
    for (let i = 0; i < this.demoTimers.length; i++) global.clearTimeout(this.demoTimers[i]);
    this.demoTimers = [];
    this.isDemo = false;
    this.demoStepLabel = '';
    this.flights = [];
    if (this.savedSession) {
      this.discovered = this.savedSession.discovered;
      this.roomItems = this.savedSession.roomItems;
      this.creatures = this.savedSession.creatures;
      this.dressedFireplace = this.savedSession.dressedFireplace;
      this.dressedTree = this.savedSession.dressedTree;
      this.wonderlandLevel = this.savedSession.wonderlandLevel;
      this.orbs = [];
      for (let i = 0; i < this.savedSession.orbIds.length; i++) {
        const o = this._createOrb(this.savedSession.orbIds[i], true);
        if (o) o.scale = 1.0;
      }
      this.savedSession = null;
    }
    this.showWhisper(this.lang === 'en' ? 'Returned to your living room session' : '已退出独立演示沙盒，恢复你的客厅存档');
    this._emitState();
  };

  HolidayWorkbench.prototype.showWhisper = function (text) {
    this.whisperCaption = { text: text, life: 3.4, maxLife: 3.4 };
  };

  HolidayWorkbench.prototype._addShockwave = function (x, y, color, maxR) {
    this.shockwaves.push({ x: x, y: y, color: color, r: 8, maxR: maxR || 75, life: 0.62, maxLife: 0.62 });
  };

  HolidayWorkbench.prototype._burstParticles = function (x, y, color, count, speed) {
    for (let i = 0; i < count; i++) {
      const ang = (Math.PI * 2 * i) / count + (Math.random() - 0.5) * 0.45;
      const spd = (0.35 + Math.random() * 0.75) * (speed || 80);
      this.particles.push({
        x: x, y: y,
        vx: Math.cos(ang) * spd,
        vy: Math.sin(ang) * spd - 14,
        r: 1.6 + Math.random() * 2.6,
        color: color,
        life: 0.45 + Math.random() * 0.35,
        maxLife: 0.8
      });
    }
  };

  HolidayWorkbench.prototype._recomputeLevel = function (silent) {
    const nextLvl = DATA.computeWonderlandLevel(this.discovered);
    if (nextLvl > this.wonderlandLevel) {
      this.wonderlandLevel = nextLvl;
      if (!silent) this.audio.levelUp(nextLvl);
    }
  };

  HolidayWorkbench.prototype._launchCombine = function (orbA, orbB) {
    const rec = DATA.lookupRecipe(orbA.elementId, orbB.elementId);
    if (!rec) {
      orbA.shake = 0.36;
      orbB.shake = 0.36;
      orbA.returning = true;
      orbB.returning = true;
      this.audio.reject();
      this.showWhisper(
        this.lang === 'en'
          ? this.elName(orbA.elementId) + ' + ' + this.elName(orbB.elementId) + ' — no festive spark yet'
          : '「' + this.elName(orbA.elementId) + '」与「' + this.elName(orbB.elementId) + '」暂时无法融合，看看下方神谕提示'
      );
      return;
    }

    orbA.locked = true;
    orbB.locked = true;
    this.selectedOrbId = null;
    const L = this._getLayout();
    const midX = L.ringCx;
    const midY = L.ringCy - 18;
    const self = this;

    this.flights.push({
      orbA: orbA, orbB: orbB,
      ax0: orbA.x, ay0: orbA.y,
      bx0: orbB.x, by0: orbB.y,
      mx: midX, my: midY,
      t: 0, dur: 0.38,
      recipe: rec,
      done: function () {
        // Remove consumed orbs (re-replenish base orbs automatically if missing!)
        const idxA = self.orbs.indexOf(orbA);
        if (idxA >= 0) self.orbs.splice(idxA, 1);
        const idxB = self.orbs.indexOf(orbB);
        if (idxB >= 0) self.orbs.splice(idxB, 1);

        // Keep 4 base orbs available on the ring if fewer than 6 orbs
        for (let bi = 0; bi < DATA.BASE_IDS.length; bi++) {
          const bid = DATA.BASE_IDS[bi];
          const hasIt = self.orbs.some(function (o) { return o.elementId === bid; });
          if (!hasIt && self.orbs.length < 7) {
            const fresh = self._createOrb(bid, true);
            if (fresh) fresh.scale = 0.35;
          }
        }

        const resId = rec.result;
        const el = DATA.ELEMENT_BY_ID[resId];
        const isNew = !self.discovered.has(resId);
        self.discovered.add(resId);

        // Spawn resulting orb onto ring (except room atmospheres stay discoverable via beads)
        const spawned = self._createOrb(resId, true);
        if (spawned) {
          spawned.x = midX;
          spawned.y = midY;
          spawned.scale = 1.25;
          spawned.returning = true;
        }

        self._addShockwave(midX, midY, el.primaryColor, 95);
        self._burstParticles(midX, midY, el.primaryColor, 20, 108);
        self._burstParticles(midX, midY, '#FFE599', 12, 85);
        self.audio.fuse(isNew, el.category);

        self._placeInRoom(resId, false);
        self._recomputeLevel(false);

        self.showWhisper(
          self.elName(rec.a) + ' + ' + self.elName(rec.b) + ' → ' + self.elName(resId)
          + (isNew ? (self.lang === 'en' ? '  ·  NEW!' : '  ·  新解锁！') : '')
        );
        self._emitState();
      }
    });
  };

  HolidayWorkbench.prototype._emitState = function () {
    if (this.cb.onStateChange) {
      this.cb.onStateChange({
        discovered: this.discovered,
        roomItems: this.roomItems,
        creatures: this.creatures,
        wonderlandLevel: this.wonderlandLevel,
        orbs: this.orbs,
        selectedOrbId: this.selectedOrbId,
        isDemo: this.isDemo,
        demoStepLabel: this.demoStepLabel
      });
    }
  };

  /* =========================================================
     Pointer Interaction (Drag/Click Orbs + Pick/Toss Creatures!)
     ========================================================= */
  HolidayWorkbench.prototype._canvasPoint = function (e) {
    const rect = this.canvas.getBoundingClientRect();
    return {
      x: (e.clientX - rect.left) * (this.width / Math.max(rect.width, 1)),
      y: (e.clientY - rect.top) * (this.height / Math.max(rect.height, 1))
    };
  };

  HolidayWorkbench.prototype._hitOrb = function (x, y) {
    const R = this._getLayout().orbRadius + 10;
    for (let i = this.orbs.length - 1; i >= 0; i--) {
      const o = this.orbs[i];
      if (o.locked) continue;
      const dx = x - o.x, dy = y - o.y;
      if (dx * dx + dy * dy <= R * R) return o;
    }
    return null;
  };

  HolidayWorkbench.prototype._hitCreature = function (x, y) {
    const L = this._getLayout();
    for (let i = this.creatures.length - 1; i >= 0; i--) {
      const c = this.creatures[i];
      const cx = c.airborne ? c.px : lerp(L.roomLeft, L.roomRight, c.u);
      const cy = (c.airborne ? c.py : L.floorY) - 22;
      const dx = x - cx, dy = y - cy;
      if (dx * dx + dy * dy <= 34 * 34) return c;
    }
    return null;
  };

  HolidayWorkbench.prototype._bindEvents = function () {
    const self = this;

    this.canvas.addEventListener('pointerdown', function (e) {
      if (self.isDemo) return;
      const pt = self._canvasPoint(e);
      const hitO = self._hitOrb(pt.x, pt.y);
      if (hitO) {
        self.audio.pick();
        self.canvas.setPointerCapture(e.pointerId);
        self.dragging = {
          kind: 'orb',
          orb: hitO,
          pointerId: e.pointerId,
          startX: pt.x, startY: pt.y,
          moved: false
        };
        hitO.returning = false;
        return;
      }

      const hitC = self._hitCreature(pt.x, pt.y);
      if (hitC) {
        self.audio.pick();
        self.canvas.setPointerCapture(e.pointerId);
        const L = self._getLayout();
        hitC.airborne = true;
        hitC.px = pt.x;
        hitC.py = pt.y + 18;
        hitC.vx = 0;
        hitC.vy = 0;
        self.dragging = {
          kind: 'creature',
          creature: hitC,
          pointerId: e.pointerId,
          lastX: pt.x, lastY: pt.y,
          vx: 0, vy: 0,
          moved: false
        };
      }
    });

    this.canvas.addEventListener('pointermove', function (e) {
      const pt = self._canvasPoint(e);
      if (!self.dragging) {
        const ho = self._hitOrb(pt.x, pt.y);
        const hc = !ho ? self._hitCreature(pt.x, pt.y) : null;
        self.hoverOrbId = ho ? ho.uid : null;
        self.hoverCreature = hc;
        self.canvas.style.cursor = (ho || hc) ? 'grab' : 'default';
        return;
      }

      self.canvas.style.cursor = 'grabbing';
      if (self.dragging.kind === 'orb') {
        const d = self.dragging;
        if (Math.hypot(pt.x - d.startX, pt.y - d.startY) > 7) d.moved = true;
        d.orb.x = pt.x;
        d.orb.y = pt.y;
      } else if (self.dragging.kind === 'creature') {
        const d = self.dragging;
        const dx = pt.x - d.lastX;
        const dy = pt.y - d.lastY;
        if (Math.hypot(dx, dy) > 4) d.moved = true;
        d.vx = lerp(d.vx, dx * 28, 0.45);
        d.vy = lerp(d.vy, dy * 28, 0.45);
        d.lastX = pt.x;
        d.lastY = pt.y;
        d.creature.px = clamp(pt.x, 30, self.width - 30);
        d.creature.py = clamp(pt.y + 18, 48, self._getLayout().floorY + 6);
      }
    });

    function endDrag(e) {
      if (!self.dragging) return;
      const d = self.dragging;
      self.dragging = null;
      self.canvas.style.cursor = 'default';
      try { self.canvas.releasePointerCapture(e.pointerId); } catch (_) {}

      if (d.kind === 'creature') {
        const c = d.creature;
        if (d.moved && Math.hypot(d.vx, d.vy) > 95) {
          self._launchCreatureToss(c, clamp(d.vx, -460, 460), clamp(d.vy, -480, -140));
        } else {
          // Gentle click on creature = fun cheerful toss upward!
          self._launchCreatureToss(c, (Math.random() < 0.5 ? -1 : 1) * (130 + Math.random() * 90), -330);
        }
        return;
      }

      const orb = d.orb;
      if (d.moved) {
        // Check drop onto another orb
        let nearest = null;
        let bestDist = self._getLayout().orbRadius * 2.55;
        for (let i = 0; i < self.orbs.length; i++) {
          const other = self.orbs[i];
          if (other === orb || other.locked) continue;
          const dist = Math.hypot(other.x - orb.x, other.y - orb.y);
          if (dist < bestDist) {
            bestDist = dist;
            nearest = other;
          }
        }
        if (nearest) {
          self._launchCombine(orb, nearest);
        } else {
          orb.returning = true;
        }
      } else {
        // Click-to-select & Click-to-combine (including self-pairing A + A by clicking selected orb again!)
        if (!self.selectedOrbId) {
          self.selectedOrbId = orb.uid;
          orb.returning = true;
          const selfRec = DATA.lookupRecipe(orb.elementId, orb.elementId);
          if (selfRec) {
            self.showWhisper(
              self.lang === 'en'
                ? 'Selected ' + self.elName(orb.elementId) + ' — click another orb, or tap again to fuse two!'
                : '已选中「' + self.elName(orb.elementId) + '」— 点击另一枚球融合，或再次点击自身二合一！'
            );
          }
          self._emitState();
        } else if (self.selectedOrbId === orb.uid) {
          const selfRec = DATA.lookupRecipe(orb.elementId, orb.elementId);
          if (selfRec) {
            const clone = self._createOrb(orb.elementId, true);
            if (clone) {
              clone.x = orb.x + 28;
              clone.y = orb.y - 14;
              clone.scale = 1.0;
              self._launchCombine(orb, clone);
            } else {
              self.selectedOrbId = null;
              self._emitState();
            }
          } else {
            self.selectedOrbId = null;
            self._emitState();
          }
        } else {
          const first = self.orbs.find(function (o) { return o.uid === self.selectedOrbId && !o.locked; });
          if (first) {
            self._launchCombine(first, orb);
          } else {
            self.selectedOrbId = orb.uid;
            self._emitState();
          }
        }
      }
    }

    this.canvas.addEventListener('pointerup', endDrag);
    this.canvas.addEventListener('pointercancel', endDrag);
  };

  /* =========================================================
     Animation Update Loop (60 fps)
     ========================================================= */
  HolidayWorkbench.prototype._update = function (dt) {
    this.time += dt;
    const L = this._getLayout();

    // Update orbs
    for (let i = 0; i < this.orbs.length; i++) {
      const o = this.orbs[i];
      o.scale = lerp(o.scale, 1.0, Math.min(1, dt * 10));
      if (o.shake > 0) o.shake = Math.max(0, o.shake - dt);
      if (o.returning && (!this.dragging || this.dragging.orb !== o)) {
        o.x = lerp(o.x, o.homeX, Math.min(1, dt * 12));
        o.y = lerp(o.y, o.homeY, Math.min(1, dt * 12));
        if (Math.hypot(o.x - o.homeX, o.y - o.homeY) < 0.8) {
          o.x = o.homeX;
          o.y = o.homeY;
          o.returning = false;
        }
      }
    }

    // Update flights
    for (let i = this.flights.length - 1; i >= 0; i--) {
      const f = this.flights[i];
      f.t += dt / f.dur;
      const u = clamp(f.t, 0, 1);
      const ease = u * u * (3 - 2 * u);
      const lift = Math.sin(u * Math.PI) * 34;
      f.orbA.x = lerp(f.ax0, f.mx, ease);
      f.orbA.y = lerp(f.ay0, f.my, ease) - lift;
      f.orbB.x = lerp(f.bx0, f.mx, ease);
      f.orbB.y = lerp(f.by0, f.my, ease) - lift;
      if (f.t >= 1) {
        this.flights.splice(i, 1);
        f.done();
      }
    }

    // Update floor creatures (patrol + parabolic toss physics!)
    for (let i = 0; i < this.creatures.length; i++) {
      const c = this.creatures[i];
      if (c.hopTimer > 0) c.hopTimer = Math.max(0, c.hopTimer - dt);
      c.squash = lerp(c.squash, 0, Math.min(1, dt * 11));

      if (this.dragging && this.dragging.kind === 'creature' && this.dragging.creature === c) {
        continue;
      }

      if (c.airborne) {
        c.vy += 880 * dt; // Gravity -9.8 m/s² scaled to canvas
        c.px += c.vx * dt;
        c.py += c.vy * dt;

        // Golden flight starlight trail
        if (Math.random() < 0.45) {
          this.particles.push({
            x: c.px, y: c.py - 18,
            vx: (Math.random() - 0.5) * 18,
            vy: (Math.random() - 0.5) * 18,
            r: 1.5 + Math.random() * 1.8,
            color: '#FFE394',
            life: 0.35, maxLife: 0.35
          });
        }

        // Room wall rebound
        if (c.px < L.roomLeft + 26) { c.px = L.roomLeft + 26; c.vx = Math.abs(c.vx) * 0.72; }
        if (c.px > L.roomRight - 26) { c.px = L.roomRight - 26; c.vx = -Math.abs(c.vx) * 0.72; }
        if (c.py < L.roomTop + 34) { c.py = L.roomTop + 34; c.vy = Math.abs(c.vy) * 0.5; }

        // Floor landing squash-stretch bounce!
        if (c.py >= L.floorY) {
          c.py = L.floorY;
          if (Math.abs(c.vy) > 120) {
            c.vy = -c.vy * 0.42;
            c.vx *= 0.68;
            c.squash = 0.34;
            this.audio.bounce();
            this._burstParticles(c.px, L.floorY, '#E2B974', 8, 52);
          } else {
            c.airborne = false;
            c.u = clamp((c.px - L.roomLeft) / Math.max(L.roomRight - L.roomLeft, 1), 0.16, 0.84);
            c.dir = c.vx >= 0 ? 1 : -1;
            c.squash = 0.25;
            c.hopTimer = 0.5;
          }
        }
      } else {
        c.u += c.dir * c.speed * dt;
        if (c.u < 0.19) { c.u = 0.19; c.dir = 1; }
        if (c.u > 0.81) { c.u = 0.81; c.dir = -1; }
      }
    }

    // Update snow
    if (this.roomItems.has('snowfall') || this.roomItems.has('winter_wonderland') || this.roomItems.has('santa_miracle')) {
      for (let i = 0; i < this.snowflakes.length; i++) {
        const s = this.snowflakes[i];
        s.y += s.vy * dt;
        s.x += (s.vx + Math.sin(this.time * 1.4 + s.phase) * 0.012) * dt;
        if (s.y > 1.02) { s.y = -0.02; s.x = Math.random(); }
        if (s.x < -0.02) s.x = 1.02;
        if (s.x > 1.02) s.x = -0.02;
      }
    }

    // Sleigh orbit
    if (this.roomItems.has('santa_miracle')) {
      this.sleighPhase = (this.sleighPhase + dt * 0.13) % 1;
    }

    // Update particles & shockwaves
    for (let i = this.particles.length - 1; i >= 0; i--) {
      const p = this.particles[i];
      p.life -= dt;
      if (p.life <= 0) { this.particles.splice(i, 1); continue; }
      p.x += p.vx * dt;
      p.y += p.vy * dt;
      p.vx *= 0.96;
      p.vy += 40 * dt;
    }

    for (let i = this.shockwaves.length - 1; i >= 0; i--) {
      const s = this.shockwaves[i];
      s.life -= dt;
      if (s.life <= 0) { this.shockwaves.splice(i, 1); continue; }
      const u = 1 - s.life / s.maxLife;
      s.r = lerp(10, s.maxR, 1 - Math.pow(1 - u, 3));
    }

    if (this.whisperCaption) {
      this.whisperCaption.life -= dt;
      if (this.whisperCaption.life <= 0) this.whisperCaption = null;
    }
  };

  /* =========================================================
     Editorial Architectural & Storybook Rendering
     ========================================================= */
  HolidayWorkbench.prototype._draw = function () {
    const ctx = this.ctx;
    const L = this._getLayout();
    const nm = this.nightMix;

    ctx.save();
    ctx.scale(this.dpr, this.dpr);
    ctx.clearRect(0, 0, L.w, L.h);

    const ink = nm > 0.5 ? 'rgba(243,237,226,' : 'rgba(19,38,30,';
    const brass = nm > 0.5 ? 'rgba(226,185,116,' : 'rgba(166,123,56,';

    // 1. Subtle Architectural Room Back-Wall, Aurora, Window & Console
    this._drawRoomArchitecture(ctx, L, ink, brass);

    // 2. Ceiling Garland & Wall Decor (Wreath, Fairy Lights, Magic Window)
    this._drawWallDecor(ctx, L, brass);

    // 3. Left Wing Fireplace & Right Wing Christmas Tree
    if (this.roomItems.has('fireplace')) {
      this._drawFireplace(ctx, L.w * 0.19, L.floorY, L.compact ? 0.78 : 1.0);
    }
    if (this.roomItems.has('xmas_tree') || this.roomItems.has('glowing_tree')) {
      this._drawTree(ctx, L.w * 0.81, L.floorY, L.compact ? 0.78 : 1.0, this.roomItems.has('glowing_tree'));
    }
    if (this.roomItems.has('santa_sleigh') && !this.roomItems.has('santa_miracle')) {
      this._drawFloorSleigh(ctx, L.w * 0.65, L.floorY - 4, L.compact ? 0.72 : 0.9);
    }

    // 4. Central Console Tabletop Props
    this._drawConsoleProps(ctx, L);

    // 5. Moonlit Snow Blanket (Winter Wonderland)
    if (this.roomItems.has('winter_wonderland')) {
      const grad = ctx.createRadialGradient(L.w * 0.5, L.floorY + 6, 12, L.w * 0.5, L.floorY + 6, L.w * 0.42);
      grad.addColorStop(0, 'rgba(235, 246, 255, 0.58)');
      grad.addColorStop(0.7, 'rgba(225, 240, 255, 0.25)');
      grad.addColorStop(1, 'rgba(225, 240, 255, 0)');
      ctx.fillStyle = grad;
      ctx.beginPath();
      ctx.ellipse(L.w * 0.5, L.floorY + 8, L.w * 0.42, 24, 0, 0, Math.PI * 2);
      ctx.fill();
    }

    // 6. Living Floor Companions (patrolling or airborne!)
    for (let i = 0; i < this.creatures.length; i++) {
      this._drawCreature(ctx, L, this.creatures[i]);
    }

    // 7. Flying Santa Sleigh Miracle across Ceiling!
    if (this.roomItems.has('santa_miracle')) {
      this._drawFlyingSleigh(ctx, L);
    }

    // 8. Falling Six-Pointed Snowflakes
    if (this.roomItems.has('snowfall') || this.roomItems.has('winter_wonderland') || this.roomItems.has('santa_miracle')) {
      this._drawSnowfall(ctx, L);
    }

    // 9. Floating Brass Holly Alchemy Ring
    this._drawHollyRing(ctx, L, brass);

    // 10. Shockwaves & Particles
    for (let i = 0; i < this.shockwaves.length; i++) {
      const s = this.shockwaves[i];
      const a = clamp(s.life / s.maxLife, 0, 1);
      ctx.strokeStyle = rgba(s.color, a * 0.7);
      ctx.lineWidth = 1.8;
      ctx.beginPath();
      ctx.arc(s.x, s.y, s.r, 0, Math.PI * 2);
      ctx.stroke();
    }

    for (let i = 0; i < this.particles.length; i++) {
      const p = this.particles[i];
      const a = clamp(p.life / p.maxLife, 0, 1);
      ctx.fillStyle = rgba(p.color, a);
      ctx.beginPath();
      ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2);
      ctx.fill();
    }

    // 11. Alchemy Orbs on the Holly Ring
    this._drawOrbs(ctx, L, ink);

    // 12. Subtle Whisper Callout at Top Center
    if (this.whisperCaption) {
      const a = clamp(this.whisperCaption.life / 0.55, 0, 1);
      ctx.save();
      ctx.globalAlpha = a;
      ctx.font = '500 12.5px "Noto Serif SC", Georgia, serif';
      ctx.textAlign = 'center';
      ctx.fillStyle = nm > 0.5 ? '#F3EDE2' : '#13261E';
      ctx.fillText(this.whisperCaption.text, L.w * 0.5, L.roomTop + 14);
      ctx.restore();
    }

    ctx.restore();
  };

  HolidayWorkbench.prototype._drawRoomArchitecture = function (ctx, L, ink, brass) {
    const hasAurora = this.roomItems.has('aurora') || this.roomItems.has('santa_miracle');

    // Flowing emerald-violet Northern Aurora under ceiling when awakened
    if (hasAurora) {
      ctx.save();
      const ribbonY = L.roomTop + 42;
      for (let r = 0; r < 2; r++) {
        const g = ctx.createLinearGradient(L.roomLeft, ribbonY, L.roomRight, ribbonY + 60);
        if (r === 0) {
          g.addColorStop(0, 'rgba(62,212,165,0)');
          g.addColorStop(0.28, 'rgba(62,212,165,0.28)');
          g.addColorStop(0.62, 'rgba(130,224,205,0.22)');
          g.addColorStop(1, 'rgba(179,158,255,0)');
        } else {
          g.addColorStop(0, 'rgba(179,158,255,0)');
          g.addColorStop(0.35, 'rgba(179,158,255,0.22)');
          g.addColorStop(0.75, 'rgba(62,212,165,0.18)');
          g.addColorStop(1, 'rgba(62,212,165,0)');
        }
        ctx.fillStyle = g;
        ctx.beginPath();
        ctx.moveTo(L.roomLeft, ribbonY + 38);
        for (let x = L.roomLeft; x <= L.roomRight; x += 28) {
          const u = (x - L.roomLeft) / (L.roomRight - L.roomLeft);
          const wave = Math.sin(u * 5.2 + this.time * (0.75 + r * 0.28) + r * 2) * 16;
          ctx.lineTo(x, ribbonY + wave + r * 12);
        }
        ctx.lineTo(L.roomRight, ribbonY + 72);
        ctx.lineTo(L.roomLeft, ribbonY + 72);
        ctx.closePath();
        ctx.fill();
      }
      ctx.restore();
    }

    // Fine architectural cornice & baseboard hairline
    ctx.strokeStyle = ink + '0.11)';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(L.roomLeft, L.roomTop + 26);
    ctx.lineTo(L.roomRight, L.roomTop + 26);
    ctx.moveTo(L.roomLeft, L.floorY);
    ctx.lineTo(L.roomRight, L.floorY);
    ctx.stroke();

    // Subtle parquet floor lines
    ctx.strokeStyle = ink + '0.05)';
    for (let i = -4; i <= 4; i++) {
      ctx.beginPath();
      ctx.moveTo(L.w * 0.5 + i * (L.w * 0.095), L.floorY);
      ctx.lineTo(L.w * 0.5 + i * (L.w * 0.145), L.floorY + 52);
      ctx.stroke();
    }

    // Central Nordic TV Console & Ambilight
    const consW = clamp(L.w * 0.32, 175, 340);
    const consX = L.w * 0.5 - consW * 0.5;
    const consY = L.floorY - 46;
    const tvW = consW * 0.78;
    const tvH = clamp(L.h * 0.16, 66, 94);
    const tvX = L.w * 0.5 - tvW * 0.5;
    const tvY = consY - tvH - 22;

    // Warm Ambilight behind TV
    const ambi = ctx.createRadialGradient(L.w * 0.5, tvY + tvH * 0.5, 10, L.w * 0.5, tvY + tvH * 0.5, tvW * 0.78);
    ambi.addColorStop(0, hasAurora ? 'rgba(91,231,189,0.22)' : 'rgba(226,165,86,0.22)');
    ambi.addColorStop(1, 'rgba(226,165,86,0)');
    ctx.fillStyle = ambi;
    ctx.fillRect(tvX - 42, tvY - 30, tvW + 84, tvH + 60);

    // Minimalist TV silhouette
    ctx.fillStyle = this.nightMix > 0.5 ? 'rgba(8,14,12,0.86)' : 'rgba(20,34,28,0.86)';
    ctx.strokeStyle = brass + '0.32)';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.roundRect ? ctx.roundRect(tvX, tvY, tvW, tvH, 4) : ctx.rect(tvX, tvY, tvW, tvH);
    ctx.fill();
    ctx.stroke();

    // Festive golden blessing inside TV when Miracle unlocked
    if (this.roomItems.has('santa_miracle')) {
      ctx.fillStyle = 'rgba(242, 206, 128, 0.9)';
      ctx.font = 'italic 13px "Instrument Serif", Georgia, serif';
      ctx.textAlign = 'center';
      ctx.fillText('Merry Christmas', L.w * 0.5, tvY + tvH * 0.54);
    }

    // Low console shelf
    ctx.fillStyle = this.nightMix > 0.5 ? 'rgba(243,237,226,0.12)' : 'rgba(182,166,144,0.34)';
    ctx.fillRect(consX, consY, consW, 10);
    ctx.strokeStyle = brass + '0.45)';
    ctx.beginPath();
    ctx.moveTo(consX, consY + 10);
    ctx.lineTo(consX + consW, consY + 10);
    ctx.stroke();

    // Frosted icicles along console if Winter Wonderland active
    if (this.roomItems.has('winter_wonderland')) {
      ctx.fillStyle = 'rgba(218, 244, 255, 0.85)';
      ctx.fillRect(consX, consY - 3, consW, 4);
      for (let x = consX + 10; x < consX + consW - 8; x += 18) {
        const drop = 5 + Math.abs(Math.sin(x * 0.27)) * 8;
        ctx.beginPath();
        ctx.moveTo(x - 3, consY + 1);
        ctx.lineTo(x + 3, consY + 1);
        ctx.lineTo(x, consY + 1 + drop);
        ctx.closePath();
        ctx.fill();
      }
    }
  };

  HolidayWorkbench.prototype._drawWallDecor = function (ctx, L, brass) {
    // 1. Cornice-wrapping ceiling garland when Landmark/Miracle active
    if (this.wonderlandLevel >= 3 || this.roomItems.has('santa_miracle')) {
      const swags = 4;
      const span = (L.roomRight - L.roomLeft) / swags;
      const baseY = L.roomTop + 26;
      ctx.save();
      for (let i = 0; i < swags; i++) {
        const x0 = L.roomLeft + i * span;
        const x1 = x0 + span;
        const xm = (x0 + x1) * 0.5;
        // Spruce drape
        ctx.strokeStyle = '#1E7A4F';
        ctx.lineWidth = 7;
        ctx.lineCap = 'round';
        ctx.beginPath();
        ctx.moveTo(x0, baseY);
        ctx.quadraticCurveTo(xm, baseY + 26, x1, baseY);
        ctx.stroke();

        // Warm fairy micro-bulbs along swag
        for (let k = 1; k <= 5; k++) {
          const u = k / 6;
          const bx = lerp(x0, x1, u);
          const by = baseY + Math.sin(u * Math.PI) * 14;
          const glow = 0.65 + 0.35 * Math.sin(this.time * 3.2 + i * 2 + k);
          ctx.fillStyle = 'rgba(255, 224, 130,' + glow.toFixed(2) + ')';
          ctx.beginPath();
          ctx.arc(bx, by, 2.3, 0, Math.PI * 2);
          ctx.fill();
        }
        // Crimson bow knot
        if (i > 0) {
          ctx.fillStyle = '#C92A3E';
          ctx.beginPath();
          ctx.ellipse(x0 - 5, baseY + 2, 6, 3.5, -0.25, 0, Math.PI * 2);
          ctx.ellipse(x0 + 5, baseY + 2, 6, 3.5, 0.25, 0, Math.PI * 2);
          ctx.fill();
          ctx.fillStyle = '#F2C96B';
          ctx.beginPath();
          ctx.arc(x0, baseY + 2, 2.5, 0, Math.PI * 2);
          ctx.fill();
        }
      }
      ctx.restore();
    }

    // 2. Warm Fairy Lights across TV wall
    if (this.roomItems.has('fairy_lights')) {
      const lx0 = L.w * 0.32, lx1 = L.w * 0.68, ly = L.floorY - 154;
      ctx.strokeStyle = brass + '0.45)';
      ctx.lineWidth = 1;
      ctx.beginPath();
      ctx.moveTo(lx0, ly);
      ctx.quadraticCurveTo(L.w * 0.5, ly + 18, lx1, ly);
      ctx.stroke();
      for (let i = 0; i <= 10; i++) {
        const u = i / 10;
        const bx = lerp(lx0, lx1, u);
        const by = ly + Math.sin(u * Math.PI) * 9;
        const pulse = 0.6 + 0.4 * Math.sin(this.time * 3.8 + i * 0.9);
        ctx.fillStyle = 'rgba(255, 214, 108,' + pulse.toFixed(2) + ')';
        ctx.beginPath();
        ctx.arc(bx, by, 3, 0, Math.PI * 2);
        ctx.fill();
      }
    }

    // 3. Holly Wreath right of TV
    if (this.roomItems.has('wreath')) {
      const wx = L.w * 0.68, wy = L.floorY - 102;
      ctx.save();
      ctx.strokeStyle = '#248C56';
      ctx.lineWidth = 8;
      ctx.beginPath();
      ctx.arc(wx, wy, 17, 0, Math.PI * 2);
      ctx.stroke();
      ctx.fillStyle = '#D42E43';
      for (let a = 0; a < 6; a++) {
        const ang = (a / 6) * Math.PI * 2;
        ctx.beginPath();
        ctx.arc(wx + Math.cos(ang) * 17, wy + Math.sin(ang) * 17, 2.2, 0, Math.PI * 2);
        ctx.fill();
      }
      // Top red bow
      ctx.beginPath();
      ctx.ellipse(wx - 5, wy - 17, 6, 3.5, -0.3, 0, Math.PI * 2);
      ctx.ellipse(wx + 5, wy - 17, 6, 3.5, 0.3, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();
    }

    // 4. Frosted Magic Window left of TV
    if (this.roomItems.has('ice_window')) {
      const wx = L.w * 0.32 - 22, wy = L.floorY - 134, ww = 44, wh = 56;
      ctx.save();
      const sky = ctx.createLinearGradient(wx, wy, wx, wy + wh);
      sky.addColorStop(0, '#0E243D');
      sky.addColorStop(1, '#2B5E8A');
      ctx.fillStyle = sky;
      ctx.fillRect(wx, wy, ww, wh);
      ctx.strokeStyle = '#D9F1FF';
      ctx.lineWidth = 2.5;
      ctx.strokeRect(wx, wy, ww, wh);
      ctx.beginPath();
      ctx.moveTo(wx + ww * 0.5, wy);
      ctx.lineTo(wx + ww * 0.5, wy + wh);
      ctx.moveTo(wx, wy + wh * 0.5);
      ctx.lineTo(wx + ww, wy + wh * 0.5);
      ctx.stroke();
      // Tiny window star
      ctx.fillStyle = '#FFF2B8';
      ctx.beginPath();
      ctx.arc(wx + 12, wy + 13, 2.2, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();
    }
  };

  HolidayWorkbench.prototype._drawFireplace = function (ctx, cx, floorY, s) {
    ctx.save();
    ctx.translate(cx, floorY);
    ctx.scale(s, s);

    // Warm orange floor reflection
    const refl = ctx.createRadialGradient(0, 6, 6, 0, 6, 78);
    refl.addColorStop(0, 'rgba(245, 126, 46, 0.36)');
    refl.addColorStop(1, 'rgba(245, 126, 46, 0)');
    ctx.fillStyle = refl;
    ctx.beginPath();
    ctx.ellipse(0, 8, 78, 18, 0, 0, Math.PI * 2);
    ctx.fill();

    // Brick mantle body
    ctx.fillStyle = '#C96A42';
    ctx.fillRect(-52, -74, 104, 74);
    // Subtle brick courses
    ctx.strokeStyle = 'rgba(255,235,210,0.34)';
    ctx.lineWidth = 1;
    for (let y = -62; y < 0; y += 12) {
      ctx.beginPath();
      ctx.moveTo(-52, y);
      ctx.lineTo(52, y);
      ctx.stroke();
    }

    // Cream stone mantel shelf
    ctx.fillStyle = '#EFE6D5';
    ctx.fillRect(-58, -82, 116, 10);
    ctx.fillRect(-58, -4, 116, 6);

    // Soot brick firebox arch
    ctx.fillStyle = '#241510';
    ctx.beginPath();
    ctx.arc(0, -34, 28, Math.PI, 0);
    ctx.lineTo(28, -4);
    ctx.lineTo(-28, -4);
    ctx.closePath();
    ctx.fill();

    // Animated 3-layer fluid flames!
    const f1 = Math.sin(this.time * 9.5) * 4;
    const f2 = Math.cos(this.time * 12.2) * 3;
    // Outer orange flame
    ctx.fillStyle = 'rgba(242, 104, 34, 0.92)';
    ctx.beginPath();
    ctx.moveTo(-18, -8);
    ctx.quadraticCurveTo(-14, -40 + f1, 0, -54 + f2);
    ctx.quadraticCurveTo(16, -38 - f1, 18, -8);
    ctx.closePath();
    ctx.fill();
    // Mid amber flame
    ctx.fillStyle = 'rgba(255, 184, 58, 0.95)';
    ctx.beginPath();
    ctx.moveTo(-12, -8);
    ctx.quadraticCurveTo(-6, -32 - f2, 2 + f1 * 0.4, -42 + f1);
    ctx.quadraticCurveTo(12, -28, 12, -8);
    ctx.closePath();
    ctx.fill();
    // Incandescent core
    ctx.fillStyle = 'rgba(255, 250, 224, 0.95)';
    ctx.beginPath();
    ctx.ellipse(0, -14, 7, 10, 0, 0, Math.PI * 2);
    ctx.fill();

    // Charred logs & brass fender bar
    ctx.fillStyle = '#4A2718';
    ctx.fillRect(-19, -11, 38, 6);
    ctx.strokeStyle = '#D4AB6A';
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.moveTo(-30, -5);
    ctx.lineTo(30, -5);
    ctx.stroke();

    // 4 Mantel Candles with Blue-Base Flames
    const candleX = [-44, -34, 32, 43];
    const candleH = [22, 15, 17, 24];
    for (let i = 0; i < 4; i++) {
      ctx.fillStyle = i % 2 === 0 ? '#F7F2E8' : '#C93244';
      ctx.fillRect(candleX[i] - 3, -82 - candleH[i], 6, candleH[i]);
      const sway = Math.sin(this.time * 7 + i * 1.6) * 1.2;
      const fy = -82 - candleH[i] - 5;
      // Golden teardrop
      ctx.fillStyle = '#FFD970';
      ctx.beginPath();
      ctx.ellipse(candleX[i] + sway, fy, 2.4, 5, 0, 0, Math.PI * 2);
      ctx.fill();
      // Blue base
      ctx.fillStyle = '#4DA6FF';
      ctx.beginPath();
      ctx.arc(candleX[i], fy + 3, 1.5, 0, Math.PI * 2);
      ctx.fill();
    }

    // Holly garland trim on mantel
    ctx.strokeStyle = '#258752';
    ctx.lineWidth = 5;
    ctx.beginPath();
    ctx.moveTo(-50, -72);
    ctx.quadraticCurveTo(0, -64, 50, -72);
    ctx.stroke();

    // Mantel Stockings (when stockings crafted or fireplace dressed!)
    if (this.dressedFireplace || this.roomItems.has('stockings')) {
      const sxList = [-42, -26, 26, 42];
      for (let i = 0; i < sxList.length; i++) {
        const sx = sxList[i];
        const sw = Math.sin(this.time * 2.2 + i) * 0.06;
        ctx.save();
        ctx.translate(sx, -72);
        ctx.rotate(sw);
        ctx.fillStyle = '#C9273C';
        ctx.fillRect(-4, 0, 8, 15);
        ctx.beginPath();
        ctx.ellipse(2, 16, 7, 4.5, 0, 0, Math.PI * 2);
        ctx.fill();
        ctx.fillStyle = '#F7F3EA';
        ctx.fillRect(-5, -2, 10, 4.5);
        ctx.restore();
      }
    }

    ctx.restore();
  };

  HolidayWorkbench.prototype._drawTree = function (ctx, cx, floorY, s, isGlowing) {
    ctx.save();
    ctx.translate(cx, floorY);
    ctx.scale(s, s);

    if (isGlowing) {
      const aura = ctx.createRadialGradient(0, -90, 12, 0, -90, 96);
      aura.addColorStop(0, 'rgba(255, 224, 122, 0.34)');
      aura.addColorStop(1, 'rgba(255, 224, 122, 0)');
      ctx.fillStyle = aura;
      ctx.beginPath();
      ctx.arc(0, -90, 96, 0, Math.PI * 2);
      ctx.fill();
    }

    // Trunk & festive rug
    ctx.fillStyle = '#C72B3E';
    ctx.beginPath();
    ctx.ellipse(0, 2, 46, 10, 0, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = '#6E4226';
    ctx.fillRect(-8, -22, 16, 24);

    // 4 sculpted evergreen tiers
    const tiers = [
      { y: -18, w: 54, h: 46 },
      { y: -52, w: 45, h: 44 },
      { y: -86, w: 35, h: 40 },
      { y: -116, w: 23, h: 36 }
    ];
    for (let i = 0; i < tiers.length; i++) {
      const t = tiers[i];
      ctx.fillStyle = i % 2 === 0 ? '#1C6E48' : '#238255';
      ctx.beginPath();
      ctx.moveTo(0, t.y - t.h);
      ctx.lineTo(-t.w, t.y);
      ctx.lineTo(t.w, t.y);
      ctx.closePath();
      ctx.fill();

      // Delicate snow dusting on bough tips
      ctx.strokeStyle = 'rgba(242, 249, 255, 0.72)';
      ctx.lineWidth = 2.4;
      ctx.beginPath();
      ctx.moveTo(-t.w * 0.85, t.y - 3);
      ctx.quadraticCurveTo(0, t.y - 10, t.w * 0.85, t.y - 3);
      ctx.stroke();
    }

    // Crimson & gold ornaments
    const ornaments = [
      [-24, -30, '#D93044'], [20, -34, '#F0C058'], [0, -48, '#D93044'],
      [-18, -68, '#F0C058'], [16, -72, '#D93044'], [-8, -100, '#F0C058'], [10, -104, '#D93044']
    ];
    for (let i = 0; i < ornaments.length; i++) {
      const o = ornaments[i];
      ctx.fillStyle = o[2];
      ctx.beginPath();
      ctx.arc(o[0], o[1], 4.2, 0, Math.PI * 2);
      ctx.fill();
    }

    // Pulsing fairy bulbs & Radiant Crowning Star if Glowing Christmas Tree
    if (isGlowing) {
      for (let i = 0; i < 10; i++) {
        const u = i / 10;
        const y = -28 - u * 108;
        const x = Math.sin(u * 12.5) * (40 * (1 - u * 0.78));
        const pulse = 0.55 + 0.45 * Math.sin(this.time * 4.5 + i);
        ctx.fillStyle = 'rgba(255, 232, 140,' + pulse.toFixed(2) + ')';
        ctx.beginPath();
        ctx.arc(x, y, 2.8, 0, Math.PI * 2);
        ctx.fill();
      }
      this._drawStar(ctx, 0, -156, 13, 5.5, '#FFE070');
    } else {
      this._drawStar(ctx, 0, -154, 7, 3, '#D4AB6A');
    }

    ctx.restore();
  };

  HolidayWorkbench.prototype._drawStar = function (ctx, cx, cy, outerR, innerR, color) {
    ctx.save();
    ctx.fillStyle = color;
    ctx.beginPath();
    for (let i = 0; i < 10; i++) {
      const ang = -Math.PI / 2 + (i * Math.PI) / 5;
      const r = i % 2 === 0 ? outerR : innerR;
      const x = cx + Math.cos(ang) * r;
      const y = cy + Math.sin(ang) * r;
      if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
    }
    ctx.closePath();
    ctx.fill();
    ctx.restore();
  };

  HolidayWorkbench.prototype._drawFloorSleigh = function (ctx, x, y, s) {
    ctx.save();
    ctx.translate(x, y);
    ctx.scale(s, s);
    // Gold runner
    ctx.strokeStyle = '#E5BA58';
    ctx.lineWidth = 3;
    ctx.beginPath();
    ctx.moveTo(-26, 0);
    ctx.lineTo(24, 0);
    ctx.quadraticCurveTo(34, 0, 32, -10);
    ctx.stroke();
    // Red sleigh body
    ctx.fillStyle = '#C9283B';
    ctx.beginPath();
    ctx.moveTo(-24, -6);
    ctx.lineTo(22, -6);
    ctx.lineTo(26, -22);
    ctx.lineTo(-14, -22);
    ctx.lineTo(-26, -28);
    ctx.closePath();
    ctx.fill();
    // Gift bag inside
    ctx.fillStyle = '#2B935C';
    ctx.fillRect(-10, -32, 12, 11);
    ctx.fillStyle = '#F2C55C';
    ctx.fillRect(4, -30, 10, 9);
    ctx.restore();
  };

  HolidayWorkbench.prototype._drawConsoleProps = function (ctx, L) {
    const props = ['cocoa', 'candle', 'gift_box', 'candy_cane', 'snow_globe', 'gingerbread_house', 'music_box', 'santa_hat'];
    const active = props.filter(function (id) { return this.roomItems.has(id); }, this);
    if (active.length === 0) return;

    const consW = clamp(L.w * 0.30, 160, 310);
    const startX = L.w * 0.5 - consW * 0.44;
    const stepX = active.length > 1 ? (consW * 0.88) / (active.length - 1) : 0;
    const baseY = L.floorY - 46;

    active.forEach((id, idx) => {
      const px = active.length === 1 ? L.w * 0.5 : startX + idx * stepX;
      ctx.save();
      ctx.translate(px, baseY);
      if (id === 'cocoa') {
        ctx.fillStyle = '#B83F32';
        ctx.fillRect(-6, -12, 12, 12);
        ctx.fillStyle = '#FFF5E8';
        ctx.fillRect(-5, -14, 10, 3);
        ctx.strokeStyle = 'rgba(255,255,255,0.5)';
        ctx.lineWidth = 1.2;
        ctx.beginPath();
        ctx.moveTo(0, -16);
        ctx.quadraticCurveTo(Math.sin(this.time * 3) * 4, -22, 0, -28);
        ctx.stroke();
      } else if (id === 'candle') {
        ctx.fillStyle = '#E89238';
        ctx.fillRect(-4, -15, 8, 15);
        ctx.fillStyle = '#FFE480';
        ctx.beginPath();
        ctx.ellipse(0, -20, 2.5, 4.5, 0, 0, Math.PI * 2);
        ctx.fill();
      } else if (id === 'gift_box') {
        ctx.fillStyle = '#D42E42';
        ctx.fillRect(-8, -15, 16, 15);
        ctx.fillStyle = '#F5CA62';
        ctx.fillRect(-2, -15, 4, 15);
        ctx.fillRect(-8, -10, 16, 3);
      } else if (id === 'candy_cane') {
        ctx.fillStyle = 'rgba(220,245,250,0.65)';
        ctx.fillRect(-6, -14, 12, 14);
        ctx.strokeStyle = '#E83A50';
        ctx.lineWidth = 2.5;
        ctx.beginPath();
        ctx.moveTo(-2, -12); ctx.lineTo(-2, -21); ctx.arc(1, -21, 3, Math.PI, 0);
        ctx.stroke();
      } else if (id === 'snow_globe') {
        ctx.fillStyle = '#7A4B2E';
        ctx.fillRect(-6, -5, 12, 5);
        ctx.fillStyle = 'rgba(130, 212, 240, 0.55)';
        ctx.beginPath();
        ctx.arc(0, -13, 9, 0, Math.PI * 2);
        ctx.fill();
        ctx.fillStyle = '#238050';
        ctx.beginPath();
        ctx.moveTo(0, -19); ctx.lineTo(-4, -10); ctx.lineTo(4, -10); ctx.closePath(); ctx.fill();
      } else if (id === 'gingerbread_house') {
        ctx.fillStyle = '#B86938';
        ctx.fillRect(-9, -13, 18, 13);
        ctx.beginPath();
        ctx.moveTo(-11, -13); ctx.lineTo(0, -23); ctx.lineTo(11, -13); ctx.closePath(); ctx.fill();
        ctx.fillStyle = '#FFE391';
        ctx.fillRect(-3, -9, 6, 6);
      } else if (id === 'music_box') {
        ctx.fillStyle = '#C98A36';
        ctx.fillRect(-8, -10, 16, 10);
        ctx.fillStyle = '#FFE699';
        ctx.beginPath();
        ctx.arc(0, -15 + Math.sin(this.time * 4) * 2, 3.5, 0, Math.PI * 2);
        ctx.fill();
      } else if (id === 'santa_hat') {
        ctx.fillStyle = '#D9263D';
        ctx.beginPath();
        ctx.moveTo(-8, -3); ctx.quadraticCurveTo(0, -20, 7, -11); ctx.lineTo(8, -3); ctx.closePath(); ctx.fill();
        ctx.fillStyle = '#FFFDF9';
        ctx.fillRect(-9, -4, 18, 4);
        ctx.beginPath(); ctx.arc(8, -11, 2.8, 0, Math.PI * 2); ctx.fill();
      }
      ctx.restore();
    });
  };

  HolidayWorkbench.prototype._drawCreature = function (ctx, L, c) {
    const cx = c.airborne ? c.px : lerp(L.roomLeft, L.roomRight, c.u);
    const hop = c.airborne ? 0 : Math.abs(Math.sin(this.time * 5.2 + c.phase)) * 5 + Math.sin(c.hopTimer * Math.PI * 3) * 8;
    const cy = (c.airborne ? c.py : L.floorY) - hop;
    const hover = this.hoverCreature === c;

    ctx.save();
    // Ground shadow
    const shadowScale = clamp(1 - (L.floorY - cy) / 220, 0.35, 1);
    ctx.fillStyle = 'rgba(15, 25, 20, 0.16)';
    ctx.beginPath();
    ctx.ellipse(cx, L.floorY + 2, 16 * shadowScale, 4.5 * shadowScale, 0, 0, Math.PI * 2);
    ctx.fill();

    ctx.translate(cx, cy);
    const sx = (1 + c.squash) * c.dir;
    const sy = 1 - c.squash * 0.85;
    ctx.scale(sx, sy);

    if (hover) {
      ctx.strokeStyle = 'rgba(226, 185, 116, 0.72)';
      ctx.lineWidth = 1.4;
      ctx.beginPath();
      ctx.arc(0, -20, 24, 0, Math.PI * 2);
      ctx.stroke();
    }

    let hatY = -36;
    if (c.elementId === 'snowman') {
      ctx.fillStyle = '#F2F7FA';
      ctx.beginPath(); ctx.arc(0, -11, 11, 0, Math.PI * 2); ctx.fill();
      ctx.beginPath(); ctx.arc(0, -26, 8, 0, Math.PI * 2); ctx.fill();
      ctx.fillStyle = '#D93446';
      ctx.fillRect(-7, -20, 14, 3.5);
      ctx.fillStyle = '#E87B2C';
      ctx.beginPath(); ctx.moveTo(6, -26); ctx.lineTo(13, -24.5); ctx.lineTo(6, -23); ctx.fill();
      hatY = -33;
    } else if (c.elementId === 'penguin') {
      ctx.fillStyle = '#253D5B';
      ctx.beginPath(); ctx.ellipse(0, -15, 10, 13, 0, 0, Math.PI * 2); ctx.fill();
      ctx.fillStyle = '#F7FAFC';
      ctx.beginPath(); ctx.ellipse(2, -14, 6.5, 9.5, 0, 0, Math.PI * 2); ctx.fill();
      ctx.fillStyle = '#2B8C59';
      ctx.fillRect(-8, -22, 16, 3.5);
      ctx.fillStyle = '#F2A33A';
      ctx.beginPath(); ctx.moveTo(8, -24); ctx.lineTo(14, -22); ctx.lineTo(8, -20); ctx.fill();
      hatY = -27;
    } else if (c.elementId === 'reindeer') {
      ctx.fillStyle = '#A86A38';
      ctx.beginPath(); ctx.ellipse(0, -14, 12, 8.5, 0, 0, Math.PI * 2); ctx.fill();
      ctx.beginPath(); ctx.arc(10, -25, 7.5, 0, Math.PI * 2); ctx.fill();
      ctx.fillRect(-8, -8, 3, 9); ctx.fillRect(5, -8, 3, 9);
      // Antlers
      ctx.strokeStyle = '#6E4222'; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.moveTo(9, -32); ctx.lineTo(6, -42); ctx.moveTo(12, -32); ctx.lineTo(16, -41); ctx.stroke();
      // Glowing crimson nose!
      ctx.fillStyle = '#FF3838';
      ctx.beginPath(); ctx.arc(18, -25, 3.2, 0, Math.PI * 2); ctx.fill();
      hatY = -33;
    } else if (c.elementId === 'arctic_fox') {
      // Starry fluffy tail
      ctx.fillStyle = '#F5FAFF';
      ctx.beginPath(); ctx.ellipse(-13, -15, 11, 6, -0.35, 0, Math.PI * 2); ctx.fill();
      // Body & head
      ctx.beginPath(); ctx.ellipse(0, -12, 11, 7.5, 0, 0, Math.PI * 2); ctx.fill();
      ctx.beginPath(); ctx.arc(9, -22, 7.5, 0, Math.PI * 2); ctx.fill();
      // Pointy ears
      ctx.beginPath(); ctx.moveTo(5, -28); ctx.lineTo(7, -36); ctx.lineTo(11, -28); ctx.fill();
      // Red scarf
      ctx.fillStyle = '#D62E43';
      ctx.fillRect(3, -17, 11, 3.5);
      // Eye & nose
      ctx.fillStyle = '#182420';
      ctx.beginPath(); ctx.arc(12, -23, 1.3, 0, Math.PI * 2); ctx.arc(16, -21, 1.4, 0, Math.PI * 2); ctx.fill();
      hatY = -29;
    } else if (c.elementId === 'gingerbread_man') {
      ctx.fillStyle = '#C47133';
      ctx.beginPath(); ctx.arc(0, -25, 6.5, 0, Math.PI * 2); ctx.fill();
      ctx.fillRect(-5, -19, 10, 12);
      ctx.fillRect(-10, -17, 20, 3.5);
      ctx.fillRect(-4.5, -7, 3.5, 7); ctx.fillRect(1, -7, 3.5, 7);
      ctx.fillStyle = '#FFF5D6';
      ctx.beginPath(); ctx.arc(0, -15, 1.4, 0, Math.PI * 2); ctx.arc(0, -11, 1.4, 0, Math.PI * 2); ctx.fill();
      hatY = -31;
    } else {
      // Christmas Elf with glowing lantern
      ctx.fillStyle = '#259660';
      ctx.beginPath(); ctx.moveTo(-8, -3); ctx.lineTo(0, -22); ctx.lineTo(8, -3); ctx.closePath(); ctx.fill();
      ctx.fillStyle = '#F7DFC4';
      ctx.beginPath(); ctx.arc(0, -25, 6, 0, Math.PI * 2); ctx.fill();
      ctx.fillStyle = '#FFE07A';
      ctx.beginPath(); ctx.arc(11, -13, 3.8, 0, Math.PI * 2); ctx.fill();
      hatY = -30;
    }

    // V6 Santa Hat bound to head bone!
    if (c.hasHat) {
      const hx = (c.elementId === 'reindeer' || c.elementId === 'arctic_fox') ? 9 : 0;
      ctx.fillStyle = '#D9263D';
      ctx.beginPath();
      ctx.moveTo(hx - 7, hatY);
      ctx.quadraticCurveTo(hx, hatY - 15, hx + 8, hatY - 8);
      ctx.lineTo(hx + 7, hatY);
      ctx.closePath();
      ctx.fill();
      ctx.fillStyle = '#FFFDF9';
      ctx.fillRect(hx - 8, hatY - 2, 16, 3.5);
      ctx.beginPath(); ctx.arc(hx + 9, hatY - 8, 2.5, 0, Math.PI * 2); ctx.fill();
    }

    ctx.restore();
  };

  HolidayWorkbench.prototype._drawFlyingSleigh = function (ctx, L) {
    const u = this.sleighPhase;
    const x = lerp(L.roomLeft - 60, L.roomRight + 60, u);
    const y = L.roomTop + 62 + Math.sin(u * Math.PI * 2) * 16;

    ctx.save();
    // Golden stardust ribbon behind sleigh
    const grad = ctx.createLinearGradient(x - 130, y, x, y);
    grad.addColorStop(0, 'rgba(255, 224, 130, 0)');
    grad.addColorStop(1, 'rgba(255, 224, 130, 0.72)');
    ctx.strokeStyle = grad;
    ctx.lineWidth = 2.4;
    ctx.beginPath();
    ctx.moveTo(x - 130, y + 6);
    ctx.quadraticCurveTo(x - 65, y - 10, x - 14, y);
    ctx.stroke();

    // Sleigh silhouette
    this._drawFloorSleigh(ctx, x - 20, y + 8, 0.65);

    // Leading Reindeer
    ctx.strokeStyle = 'rgba(245, 206, 118, 0.75)';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(x + 2, y - 2);
    ctx.lineTo(x + 30, y - 4);
    ctx.stroke();
    ctx.fillStyle = '#B8763C';
    ctx.beginPath(); ctx.ellipse(x + 34, y - 3, 9, 5, -0.15, 0, Math.PI * 2); ctx.fill();
    ctx.beginPath(); ctx.arc(x + 43, y - 9, 4.5, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = '#FF4242';
    ctx.beginPath(); ctx.arc(x + 48, y - 9, 2, 0, Math.PI * 2); ctx.fill();

    ctx.restore();
  };

  HolidayWorkbench.prototype._drawSnowfall = function (ctx, L) {
    ctx.save();
    for (let i = 0; i < this.snowflakes.length; i++) {
      const s = this.snowflakes[i];
      const sx = L.roomLeft + s.x * (L.roomRight - L.roomLeft);
      const sy = L.roomTop + s.y * (L.floorY - L.roomTop + 34);
      ctx.fillStyle = this.nightMix > 0.5 ? 'rgba(240, 248, 255, 0.78)' : 'rgba(130, 185, 224, 0.65)';
      ctx.beginPath();
      ctx.arc(sx, sy, s.r, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.restore();
  };

  HolidayWorkbench.prototype._drawHollyRing = function (ctx, L, brass) {
    ctx.save();
    // Soft ambient halo beneath ring
    const glow = ctx.createRadialGradient(L.ringCx, L.ringCy, 14, L.ringCx, L.ringCy, L.ringRx * 1.15);
    glow.addColorStop(0, 'rgba(226, 185, 116, 0.16)');
    glow.addColorStop(1, 'rgba(226, 185, 116, 0)');
    ctx.fillStyle = glow;
    ctx.beginPath();
    ctx.ellipse(L.ringCx, L.ringCy, L.ringRx * 1.15, L.ringRy * 1.45, 0, 0, Math.PI * 2);
    ctx.fill();

    // Twin burnished brass ellipses
    ctx.strokeStyle = brass + '0.58)';
    ctx.lineWidth = 1.6;
    ctx.beginPath();
    ctx.ellipse(L.ringCx, L.ringCy, L.ringRx, L.ringRy, 0, 0, Math.PI * 2);
    ctx.stroke();

    ctx.strokeStyle = brass + '0.26)';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.ellipse(L.ringCx, L.ringCy, L.ringRx * 0.88, L.ringRy * 0.84, 0, 0, Math.PI * 2);
    ctx.stroke();

    // Holly leaf sprigs & crimson berries at top/bottom cardinal vertices (never collides with side orbs!)
    const sprigs = [Math.PI * 0.5, Math.PI * 1.5];
    for (let i = 0; i < sprigs.length; i++) {
      const a = sprigs[i];
      const hx = L.ringCx + Math.cos(a) * L.ringRx;
      const hy = L.ringCy + Math.sin(a) * L.ringRy;
      ctx.fillStyle = '#248252';
      ctx.beginPath();
      ctx.ellipse(hx - 6, hy, 6, 3, -0.4, 0, Math.PI * 2);
      ctx.ellipse(hx + 6, hy, 6, 3, 0.4, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = '#C92B3E';
      ctx.beginPath();
      ctx.arc(hx, hy, 2.3, 0, Math.PI * 2);
      ctx.fill();
    }

    // Center subtle instruction prompt
    ctx.fillStyle = this.nightMix > 0.5 ? 'rgba(243,237,226,0.38)' : 'rgba(19,38,30,0.36)';
    ctx.font = (L.compact ? '500 9.5px' : '500 10.5px') + ' "Inter", "Noto Sans SC", sans-serif';
    ctx.textAlign = 'center';
    const prompt = L.compact
      ? (this.lang === 'en' ? 'TAP OR DRAG TWO ORBS' : '点选或拖拽两球融合')
      : (this.lang === 'en'
          ? 'HOLLY ALCHEMY RING · DRAG OR TAP TWO ORBS TO FUSE'
          : '冬青炼金星环 · 拖拽或点选两球相融（双击可自融）');
    ctx.fillText(prompt, L.ringCx, L.ringCy - (L.compact ? 8 : 2));

    ctx.restore();
  };

  HolidayWorkbench.prototype._drawOrbs = function (ctx, L, ink) {
    const R = L.orbRadius;
    // If dragging an orb near another orb, draw golden magnetic tether!
    if (this.dragging && this.dragging.kind === 'orb' && this.dragging.moved) {
      const dragOrb = this.dragging.orb;
      for (let i = 0; i < this.orbs.length; i++) {
        const other = this.orbs[i];
        if (other === dragOrb || other.locked) continue;
        const dist = Math.hypot(other.x - dragOrb.x, other.y - dragOrb.y);
        if (dist < R * 3.0) {
          const valid = !!DATA.lookupRecipe(dragOrb.elementId, other.elementId);
          ctx.strokeStyle = valid ? 'rgba(235, 192, 92, 0.85)' : 'rgba(200, 120, 110, 0.4)';
          ctx.lineWidth = valid ? 2.2 : 1.2;
          ctx.setLineDash([4, 4]);
          ctx.beginPath();
          ctx.moveTo(dragOrb.x, dragOrb.y);
          ctx.lineTo(other.x, other.y);
          ctx.stroke();
          ctx.setLineDash([]);
        }
      }
    }

    for (let i = 0; i < this.orbs.length; i++) {
      const orb = this.orbs[i];
      const el = DATA.ELEMENT_BY_ID[orb.elementId];
      if (!el) continue;

      const bob = (this.dragging && this.dragging.orb === orb) ? 0 : Math.sin(this.time * 2.4 + orb.phase) * 3.2;
      const shakeX = orb.shake > 0 ? Math.sin(orb.shake * 48) * 5 : 0;
      const ox = orb.x + shakeX;
      const oy = orb.y + bob;
      const isSel = orb.uid === this.selectedOrbId;
      const isHov = orb.uid === this.hoverOrbId;
      const rad = R * orb.scale * (isHov || isSel ? 1.1 : 1.0);

      ctx.save();
      // Soft ambient drop shadow
      ctx.fillStyle = 'rgba(12, 22, 18, 0.16)';
      ctx.beginPath();
      ctx.ellipse(ox, oy + rad + 5, rad * 0.72, 4.2, 0, 0, Math.PI * 2);
      ctx.fill();

      // Selection golden ring
      if (isSel) {
        ctx.strokeStyle = '#E2B974';
        ctx.lineWidth = 2;
        ctx.beginPath();
        ctx.arc(ox, oy, rad + 6, 0, Math.PI * 2);
        ctx.stroke();
      }

      // Luminous blown-glass ornament sphere
      const grad = ctx.createRadialGradient(ox - rad * 0.34, oy - rad * 0.34, rad * 0.12, ox, oy, rad);
      grad.addColorStop(0, '#FFFDF7');
      grad.addColorStop(0.28, el.accentColor);
      grad.addColorStop(0.84, el.primaryColor);
      grad.addColorStop(1, rgba(el.primaryColor, 0.92));

      ctx.fillStyle = grad;
      ctx.beginPath();
      ctx.arc(ox, oy, rad, 0, Math.PI * 2);
      ctx.fill();

      // Delicate glass specular rim
      ctx.strokeStyle = 'rgba(255, 252, 240, 0.55)';
      ctx.lineWidth = 1.2;
      ctx.stroke();

      // Element monogram label beneath orb
      ctx.fillStyle = ink + (isSel || isHov ? '0.96)' : '0.78)');
      ctx.font = '500 11.5px "Noto Sans SC", "Inter", sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText(this.elName(el.id), ox, oy + rad + 16);
      ctx.restore();
    }
  };

  HolidayWorkbench.prototype._loop = function (ts) {
    if (!this.lastTs) this.lastTs = ts;
    const dt = clamp((ts - this.lastTs) / 1000, 0.001, 0.05);
    this.lastTs = ts;
    this._update(dt);
    this._draw();
    this.rafId = global.requestAnimationFrame(this._loop);
  };

  global.HolidayWorkbench = HolidayWorkbench;
})(window);
