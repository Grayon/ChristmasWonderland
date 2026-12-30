/* Christmas Wonderland — Procedural Winter Celesta, Sleigh Bells & Hearth Crackle Audio Engine (Zero External Files) */
(function (global) {
  'use strict';

  function WinterAudio() {
    this.ctx = null;
    this.enabled = false;
    this.noiseBuffer = null;
  }

  WinterAudio.prototype._ensure = function () {
    if (!this.enabled) return null;
    if (!this.ctx) {
      const AC = global.AudioContext || global.webkitAudioContext;
      if (!AC) return null;
      this.ctx = new AC();
      this._buildNoiseBuffer();
    }
    if (this.ctx.state === 'suspended') {
      this.ctx.resume().catch(function () {});
    }
    return this.ctx;
  };

  WinterAudio.prototype._buildNoiseBuffer = function () {
    if (!this.ctx) return;
    const rate = this.ctx.sampleRate;
    const len = Math.floor(rate * 0.45);
    const buf = this.ctx.createBuffer(1, len, rate);
    const data = buf.getChannelData(0);
    for (let i = 0; i < len; i++) {
      data[i] = (Math.random() * 2 - 1) * Math.exp(-i / (rate * 0.14));
    }
    this.noiseBuffer = buf;
  };

  WinterAudio.prototype.setEnabled = function (flag) {
    this.enabled = !!flag;
    if (this.enabled) {
      this._ensure();
      this.celesta(783.99, 0.24, 0.08, 0);
      this.celesta(1046.5, 0.36, 0.07, 0.08);
    }
  };

  WinterAudio.prototype.isEnabled = function () {
    return this.enabled;
  };

  WinterAudio.prototype.celesta = function (freq, duration, gainPeak, delay) {
    const ctx = this._ensure();
    if (!ctx) return;
    const now = ctx.currentTime + (delay || 0);
    const osc = ctx.createOscillator();
    const overtone = ctx.createOscillator();
    const g = ctx.createGain();
    const og = ctx.createGain();

    osc.type = 'sine';
    osc.frequency.setValueAtTime(freq, now);
    overtone.type = 'triangle';
    overtone.frequency.setValueAtTime(freq * 2.0, now);

    g.gain.setValueAtTime(0.0001, now);
    g.gain.exponentialRampToValueAtTime(gainPeak || 0.08, now + 0.012);
    g.gain.exponentialRampToValueAtTime(0.0001, now + (duration || 0.45));

    og.gain.setValueAtTime(0.0001, now);
    og.gain.exponentialRampToValueAtTime((gainPeak || 0.08) * 0.22, now + 0.008);
    og.gain.exponentialRampToValueAtTime(0.0001, now + (duration || 0.45) * 0.45);

    osc.connect(g);
    overtone.connect(og);
    og.connect(g);
    g.connect(ctx.destination);

    osc.start(now);
    overtone.start(now);
    osc.stop(now + (duration || 0.45) + 0.03);
    overtone.stop(now + (duration || 0.45) + 0.03);
  };

  WinterAudio.prototype.sleighJingle = function (delay) {
    const ctx = this._ensure();
    if (!ctx || !this.noiseBuffer) return;
    const now = ctx.currentTime + (delay || 0);
    const src = ctx.createBufferSource();
    src.buffer = this.noiseBuffer;

    const filter = ctx.createBiquadFilter();
    filter.type = 'bandpass';
    filter.frequency.setValueAtTime(5200, now);
    filter.Q.setValueAtTime(6.5, now);

    const g = ctx.createGain();
    g.gain.setValueAtTime(0.0001, now);
    g.gain.linearRampToValueAtTime(0.09, now + 0.015);
    g.gain.exponentialRampToValueAtTime(0.0001, now + 0.28);

    src.connect(filter);
    filter.connect(g);
    g.connect(ctx.destination);
    src.start(now);
    src.stop(now + 0.3);

    this.celesta(2093.0, 0.22, 0.032, delay || 0);
    this.celesta(2637.0, 0.26, 0.026, (delay || 0) + 0.045);
  };

  WinterAudio.prototype.hearthCrackle = function () {
    const ctx = this._ensure();
    if (!ctx || !this.noiseBuffer) return;
    const now = ctx.currentTime;
    const src = ctx.createBufferSource();
    src.buffer = this.noiseBuffer;

    const lp = ctx.createBiquadFilter();
    lp.type = 'lowpass';
    lp.frequency.setValueAtTime(920, now);

    const g = ctx.createGain();
    g.gain.setValueAtTime(0.001, now);
    g.gain.linearRampToValueAtTime(0.11, now + 0.03);
    g.gain.exponentialRampToValueAtTime(0.0001, now + 0.35);

    src.connect(lp);
    lp.connect(g);
    g.connect(ctx.destination);
    src.start(now);
    src.stop(now + 0.38);
  };

  WinterAudio.prototype.pick = function () {
    this.celesta(587.33, 0.14, 0.055, 0);
  };

  WinterAudio.prototype.spawn = function () {
    this.celesta(659.25, 0.24, 0.055, 0);
    this.celesta(987.77, 0.28, 0.04, 0.05);
  };

  WinterAudio.prototype.reject = function () {
    const ctx = this._ensure();
    if (!ctx) return;
    const now = ctx.currentTime;
    const osc = ctx.createOscillator();
    const g = ctx.createGain();
    osc.type = 'triangle';
    osc.frequency.setValueAtTime(210, now);
    osc.frequency.exponentialRampToValueAtTime(132, now + 0.16);
    g.gain.setValueAtTime(0.06, now);
    g.gain.exponentialRampToValueAtTime(0.0001, now + 0.18);
    osc.connect(g);
    g.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + 0.2);
  };

  WinterAudio.prototype.fuse = function (isNew, category) {
    if (!this.enabled) return;
    if (category === 'WONDERLAND') {
      [523.25, 659.25, 783.99, 987.77, 1318.5].forEach((f, i) => {
        this.celesta(f, 0.72, 0.065, i * 0.065);
      });
      this.sleighJingle(0.14);
    } else if (category === 'CREATURE') {
      this.celesta(587.33, 0.32, 0.065, 0);
      this.celesta(880.0, 0.42, 0.06, 0.07);
      this.sleighJingle(0.04);
    } else if (category === 'LANDMARK_WALL') {
      this.hearthCrackle();
      this.celesta(392.0, 0.45, 0.065, 0);
      this.celesta(493.88, 0.48, 0.06, 0.07);
      this.celesta(783.99, 0.56, 0.065, 0.14);
    } else {
      const base = isNew ? 659.25 : 523.25;
      this.celesta(base, 0.36, 0.065, 0);
      this.celesta(base * 1.25, 0.42, 0.058, 0.065);
      if (isNew) this.celesta(base * 1.5, 0.52, 0.055, 0.13);
    }
  };

  WinterAudio.prototype.toss = function () {
    const ctx = this._ensure();
    if (!ctx) return;
    const now = ctx.currentTime;
    const osc = ctx.createOscillator();
    const g = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(340, now);
    osc.frequency.exponentialRampToValueAtTime(840, now + 0.18);
    g.gain.setValueAtTime(0.045, now);
    g.gain.exponentialRampToValueAtTime(0.0001, now + 0.2);
    osc.connect(g);
    g.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + 0.22);
    this.sleighJingle(0.02);
  };

  WinterAudio.prototype.bounce = function () {
    const ctx = this._ensure();
    if (!ctx) return;
    const now = ctx.currentTime;
    const osc = ctx.createOscillator();
    const g = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(240, now);
    osc.frequency.exponentialRampToValueAtTime(420, now + 0.09);
    g.gain.setValueAtTime(0.06, now);
    g.gain.exponentialRampToValueAtTime(0.0001, now + 0.14);
    osc.connect(g);
    g.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + 0.16);
  };

  WinterAudio.prototype.dressUp = function () {
    this.celesta(1046.5, 0.24, 0.065, 0);
    this.celesta(1567.98, 0.42, 0.06, 0.075);
  };

  WinterAudio.prototype.levelUp = function (lvl) {
    const chords = [
      [523.25, 659.25],
      [523.25, 659.25, 783.99],
      [587.33, 739.99, 880.0],
      [523.25, 659.25, 783.99, 1046.5],
      [659.25, 783.99, 987.77, 1318.5],
      [523.25, 659.25, 783.99, 987.77, 1174.66, 1567.98]
    ];
    const notes = chords[Math.min(Math.max(lvl, 0), chords.length - 1)];
    notes.forEach((f, idx) => {
      this.celesta(f, 0.68, 0.06, idx * 0.06);
    });
    if (lvl >= 4) this.sleighJingle(0.18);
  };

  global.WinterAudio = WinterAudio;
})(window);
