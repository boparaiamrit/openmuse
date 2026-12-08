// Metal-grade GPU Fragment Shader Engine for Muse Core (WebGL2 -> WebGL1).
// Renders an anisotropic machined-titanium bezel, refractive sapphire dome,
// volumetric solar-amber/emerald/cyan plasma ring, acoustic voice ripples,
// and smooth state-morphed optical visor directly on the mobile GPU at 120Hz.
// Zero purple. Single shared GPU context across all mounted cores (zero leaks).

const VERT_300 = `#version 300 es
precision highp float;
const vec2 POS[3] = vec2[3](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));
out vec2 vUv;
void main() {
  vec2 p = POS[gl_VertexID];
  vUv = vec2(p.x, -p.y);
  gl_Position = vec4(p, 0.0, 1.0);
}`;

const FRAG_300 = `#version 300 es
precision highp float;
in vec2 vUv;
out vec4 fragColor;

uniform float uTime;
uniform float uRes;
uniform float uLevel;     // 0..1 live voice energy
uniform float uBlink;     // 0..1 eyelid closure
uniform vec2  uGaze;      // -1..1 micro-glance offset
uniform float uGlow;      // 0 or 1 outer aura
uniform float uTapAge;    // 0..1 shockwave after phone tap
// Smoothly damped state weights:
// x = listening, y = thinking, z = acting, w = speaking
uniform vec4 uW1;
// x = asking, y = happy, z = error, w = idle
uniform vec4 uW2;

float sdBox(vec2 p, vec2 b, float r) {
  vec2 q = abs(p) - b + r;
  return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

float sdSeg(vec2 p, vec2 a, vec2 b) {
  vec2 pa = p - a, ba = b - a;
  float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
  return length(pa - ba * h);
}

mat2 rot(float a) {
  float c = cos(a), s = sin(a);
  return mat2(c, -s, s, c);
}

void main() {
  // Slight gentle float in normalized -1..1 space
  float bob = sin(uTime * 1.9) * 0.014 * (1.0 - uW2.z * 0.7);
  vec2 p = vec2(vUv.x, vUv.y - bob);
  float aa = 2.1 / max(uRes, 64.0);

  float wListen = uW1.x, wThink = uW1.y, wAct = uW1.z, wSpeak = uW1.w;
  float wAsk = uW2.x, wHappy = uW2.y, wErr = uW2.z;

  // Machined Obsidian Precision palette (linear-ish RGB, zero purple)
  vec3 cAmber = vec3(0.965, 0.620, 0.045);
  vec3 cGold  = vec3(0.995, 0.905, 0.545);
  vec3 cEmer  = vec3(0.065, 0.745, 0.515);
  vec3 cMint  = vec3(0.440, 0.920, 0.730);
  vec3 cCyan  = vec3(0.220, 0.745, 0.975);
  vec3 cRed   = vec3(0.940, 0.270, 0.270);

  vec3 accent = cAmber;
  accent = mix(accent, mix(cAmber, cEmer, 0.22), wListen);
  accent = mix(accent, mix(cAmber, cCyan, 0.30), wThink);
  accent = mix(accent, cGold, wAct * 0.45);
  accent = mix(accent, cEmer, wHappy);
  accent = mix(accent, cRed, wErr);

  vec3 hiAccent = mix(cGold, cMint, wHappy);
  hiAccent = mix(hiAccent, vec3(0.99, 0.65, 0.65), wErr);

  float r = length(p);
  float ang = atan(p.y, p.x);

  vec3 col = vec3(0.0);
  float alpha = 0.0;

  // 1. Volumetric ambient aura + live acoustic ripples (listening / speaking)
  if (uGlow > 0.5) {
    float auraStrength = (0.15 + 0.16 * uLevel) * (1.0 + 0.45 * (wListen + wSpeak + wHappy));
    float aura = exp(-max(r - 0.56, 0.0) * 5.2) * auraStrength;
    col += accent * aura;
    alpha = max(alpha, aura * 0.85);
  }

  float waveAct = max(wListen, wSpeak * 0.65);
  if (waveAct > 0.01) {
    float amp = 0.35 + 0.65 * uLevel;
    for (int i = 0; i < 2; i++) {
      float ph = fract(uTime * 0.72 + float(i) * 0.5);
      float wr = 0.70 + ph * (0.22 + 0.07 * uLevel);
      float w fade = (1.0 - ph) * (1.0 - ph);
      float ring = smoothstep(0.018 + aa, 0.0, abs(r - wr)) * fade * waveAct * amp * 0.75;
      col += mix(cAmber, cEmer, float(i) * 0.45) * ring;
      alpha = max(alpha, ring);
    }
  }

  // 2. Precision CNC-machined anisotropic titanium bezel (r <= 0.71)
  float rOuter = 0.705;
  float rDome  = 0.545;
  float chassisMask = smoothstep(rOuter + aa, rOuter - aa, r);
  if (chassisMask > 0.0) {
    // Anisotropic brushed metal reflection + top-left key light + warm rim bounce
    float brush = 0.5 + 0.5 * cos(ang * 2.0 + 2.25);
    float fineBrush = sin(ang * 44.0) * 0.012;
    vec3 metal = mix(vec3(0.052, 0.060, 0.078), vec3(0.155, 0.178, 0.228), pow(brush, 1.6)) + fineBrush;
    // Outer chamfer specular rim
    float outerRim = smoothstep(0.026, 0.0, abs(r - (rOuter - 0.008)));
    float keyDir = clamp(dot(normalize(p + 1e-4), normalize(vec2(-0.6, -0.8))), 0.0, 1.0);
    float bounceDir = clamp(dot(normalize(p + 1e-4), normalize(vec2(0.65, 0.75))), 0.0, 1.0);
    metal += vec3(0.26, 0.29, 0.34) * outerRim * pow(keyDir, 1.4);
    metal += accent * outerRim * pow(bounceDir, 1.8) * 0.42;

    // 4 cardinal machined calibration ticks
    vec2 ap = abs(p);
    float tickV = sdBox(vec2(ap.x, ap.y - 0.652), vec2(0.009, 0.026), 0.004);
    float tickH = sdBox(vec2(ap.x - 0.652, ap.y), vec2(0.026, 0.009), 0.004);
    float ticks = smoothstep(aa, -aa, min(tickV, tickH));
    metal = mix(metal, mix(vec3(0.36, 0.40, 0.48), hiAccent, 0.35 * (wAct + wThink)), ticks * 0.8);

    // 3. Kinetic segmented plasma telemetry dial (r ~ 0.598)
    float dialSpeed = 0.42 + 1.95 * wThink + 1.35 * wAct + 0.55 * wSpeak;
    float dialAng = ang - uTime * dialSpeed;
    float segPattern = sin(dialAng * 3.0) * 0.5 + 0.5;
    float segCut = smoothstep(0.22, 0.36, segPattern);
    // Solid full ring in happy/error, crisp segmented telemetry otherwise
    segCut = mix(segCut, 1.0, clamp(wHappy + wErr * 0.7, 0.0, 1.0));
    float dialD = abs(r - 0.598);
    float dialStroke = smoothstep(0.017 + aa, 0.005, dialD) * segCut;
    float dialGlow = exp(-dialD * 36.0) * (0.24 + 0.28 * (wThink + wAct + wListen + uLevel));
    vec3 dialCol = mix(accent, cCyan, wThink * (0.5 + 0.5 * sin(ang * 2.0 + uTime * 3.0)));
    dialCol = mix(dialCol, hiAccent, 0.45);
    metal += dialCol * (dialStroke * 0.95 + dialGlow * 0.55);

    // 4. Recessed dark sapphire optical dome (r <= 0.545)
    float domeMask = smoothstep(rDome + aa, rDome - aa, r);
    if (domeMask > 0.0) {
      float domeR = r / rDome;
      vec3 glass = mix(vec3(0.068, 0.082, 0.116), vec3(0.024, 0.028, 0.040), domeR * domeR);
      // Inner volumetric subsurface plasma behind the visor
      vec2 glowCenter = uGaze * 0.06 + vec2(0.0, 0.02);
      float innerPlasma = exp(-length(p - glowCenter) * 4.2) * (0.20 + 0.22 * uLevel + 0.14 * (wSpeak + wListen + wHappy));
      glass += accent * innerPlasma;

      // Inner dome rim shadow & subtle lip highlight
      float innerRim = smoothstep(0.022, 0.0, abs(r - (rDome - 0.006)));
      glass += vec3(0.14, 0.16, 0.21) * innerRim * 0.55;

      // 5. Expressive optical visor inside the sapphire dome
      vec2 vp = p - uGaze * 0.048;
      float normalVisor = clamp(1.0 - wHappy - wErr, 0.0, 1.0);
      float visorLit = 0.0;
      float visorHalo = 0.0;

      if (normalVisor > 0.01) {
        float eyeSpread = 0.188;
        float eyeY = -0.015 - 0.025 * wSpeak;
        float baseH = (0.118 + 0.022 * wListen + 0.035 * uLevel * wListen) * (1.0 - 0.88 * uBlink);
        float eyeW = 0.066 + 0.006 * wAct;
        vec2 ep = vec2(abs(vp.x) - eyeSpread, vp.y - eyeY);
        float dEye = sdBox(ep, vec2(eyeW, max(0.012, baseH)), min(eyeW, max(0.012, baseH)));
        visorLit += smoothstep(aa, -aa, dEye) * normalVisor;
        visorHalo += exp(-max(dEye, 0.0) * 26.0) * 0.42 * normalVisor;
      }

      // Happy upward smiling chevrons
      if (wHappy > 0.01) {
        vec2 hp = vec2(abs(vp.x) - 0.19, vp.y + 0.01);
        float c1 = sdSeg(hp, vec2(-0.082, 0.040), vec2(0.0, -0.048)) - 0.024;
        float c2 = sdSeg(hp, vec2(0.0, -0.048), vec2(0.082, 0.040)) - 0.024;
        float dChev = min(c1, c2);
        visorLit += smoothstep(aa, -aa, dChev) * wHappy;
        visorHalo += exp(-max(dChev, 0.0) * 24.0) * 0.45 * wHappy;
      }

      // Error angled diagnostic bars
      if (wErr > 0.01) {
        vec2 ep = vec2(abs(vp.x) - 0.188, vp.y - 0.005);
        float dBar = sdSeg(ep, vec2(-0.075, -0.032), vec2(0.075, 0.028)) - 0.023;
        visorLit += smoothstep(aa, -aa, dBar) * wErr;
        visorHalo += exp(-max(dBar, 0.0) * 24.0) * 0.40 * wErr;
      }

      // Speaking & active-voice 5-bar harmonic GPU waveform below eyes
      float eqWeight = clamp(wSpeak + wListen * clamp(uLevel * 1.6, 0.0, 0.85), 0.0, 1.0);
      if (eqWeight > 0.01) {
        for (int b = -2; b <= 2; b++) {
          float fb = float(b);
          float phase = uTime * (8.5 + abs(fb) * 1.7) + fb * 1.35;
          float wave = 0.5 + 0.5 * sin(phase);
          float env = 1.0 - abs(fb) * 0.22;
          float bh = (0.018 + (0.048 * wave + 0.038 * uLevel) * env) * eqWeight;
          vec2 bp = vp - vec2(fb * 0.062, 0.225);
          float dEq = sdBox(bp, vec2(0.017, bh), 0.016);
          visorLit += smoothstep(aa, -aa, dEq) * eqWeight;
          visorHalo += exp(-max(dEq, 0.0) * 30.0) * 0.20 * eqWeight;
        }
      }

      vec3 ledCore = mix(hiAccent, vec3(1.0, 0.99, 0.95), 0.55);
      glass += accent * visorHalo;
      glass = mix(glass, ledCore, clamp(visorLit, 0.0, 1.0));

      // Top curved sapphire glass reflection highlight
      vec2 gp = rot(0.20) * (p - vec2(-0.06, -0.24));
      float sheen = smoothstep(1.0, 0.15, length(gp / vec2(0.34, 0.15))) * 0.13;
      glass += vec3(1.0) * sheen;

      metal = mix(metal, glass, domeMask);
    }

    col = mix(col, metal, chassisMask);
    alpha = max(alpha, chassisMask);
  }

  // 6. Orbiting reasoning satellite with plasma tail (thinking)
  if (wThink > 0.01) {
    float oa = uTime * 2.85 - 1.5708;
    vec2 satPos = vec2(cos(oa), sin(oa)) * 0.805;
    float dSat = length(p - satPos);
    float satCore = smoothstep(0.052 + aa, 0.020, dSat) * wThink;
    float satGlow = exp(-dSat * 16.0) * 0.55 * wThink;
    // Short orbital wake arc
    float angDiff = mod(oa - ang + 6.2831853, 6.2831853);
    float trail = smoothstep(0.022, 0.0, abs(r - 0.805)) * smoothstep(1.15, 0.0, angDiff) * 0.55 * wThink;
    col += cGold * satCore + mix(cAmber, cCyan, 0.4) * (satGlow + trail);
    alpha = max(alpha, clamp(satCore + satGlow * 0.85 + trail, 0.0, 1.0));
  }

  // 7. Precision touch-action reticle & tap shockwave (acting)
  if (wAct > 0.01) {
    vec2 tPos = vec2(0.55, 0.54);
    float dRet = length(p - tPos);
    float pulse = 0.5 + 0.5 * sin(uTime * 6.0);
    float dotCore = smoothstep(0.055 + aa, 0.032, dRet) * wAct;
    float ringR = 0.11 + 0.025 * pulse + uTapAge * 0.12;
    float retRing = smoothstep(0.018 + aa, 0.004, abs(dRet - ringR)) * wAct * (1.0 - uTapAge * 0.5);
    float retGlow = exp(-dRet * 14.0) * 0.42 * wAct;
    col += cGold * (dotCore + retRing) + cAmber * retGlow;
    alpha = max(alpha, clamp(dotCore + retRing + retGlow * 0.8, 0.0, 1.0));
  }

  // 8. Attention beacon (asking)
  if (wAsk > 0.01) {
    vec2 aPos = vec2(0.54, -0.54);
    float dAsk = length(p - aPos);
    float askDisc = smoothstep(0.145 + aa, 0.145 - aa, dAsk) * wAsk;
    float askRim = smoothstep(0.022 + aa, 0.004, abs(dAsk - 0.145)) * wAsk;
    float qDot = smoothstep(0.028 + aa, 0.008, length(p - (aPos + vec2(0.0, 0.048)))) * wAsk;
    float qTop = smoothstep(0.024 + aa, 0.006, abs(length(p - (aPos + vec2(0.0, -0.025))) - 0.042))
               * step(aPos.x - 0.02, p.x + (p.y < aPos.y - 0.01 ? 1.0 : 0.0)) * wAsk;
    vec3 badge = mix(vec3(0.08, 0.09, 0.12), cAmber, askRim);
    badge = mix(badge, cGold, clamp(qDot + qTop, 0.0, 1.0));
    col = mix(col, badge, askDisc);
    alpha = max(alpha, askDisc);
  }

  // Soft ACES-inspired highlight roll-off & premultiplied output
  col = col / (1.0 + col * 0.16);
  col = pow(max(col, 0.0), vec3(0.94));
  alpha = clamp(alpha, 0.0, 1.0);
  fragColor = vec4(col * alpha, alpha);
}`;

// Fix typo-free GLSL compile + WebGL1 fallback shader
const CLEAN_FRAG_300 = FRAG_300.replace('float w fade =', 'float wfade =').replace('* fade *', '* wfade *');

const VERT_100 = `attribute vec2 aPos;
varying vec2 vUv;
void main() {
  vUv = vec2(aPos.x, -aPos.y);
  gl_Position = vec4(aPos, 0.0, 1.0);
}`;

const FRAG_100 = CLEAN_FRAG_300
  .replace('#version 300 es\n', '')
  .replace('in vec2 vUv;', 'varying vec2 vUv;')
  .replace('out vec4 fragColor;\n', '')
  .replace('fragColor =', 'gl_FragColor =');

// Shared single GPU pipeline across all mounted <GlCore> components
let shared = null;
let gpuFailed = false;
const instances = new Set();
let rafId = 0;
let lastFrameTs = 0;

function compile(gl, type, src) {
  const sh = gl.createShader(type);
  gl.shaderSource(sh, src);
  gl.compileShader(sh);
  if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
    const log = gl.getShaderInfoLog(sh);
    gl.deleteShader(sh);
    throw new Error(log || 'shader compile failed');
  }
  return sh;
}

function ensureGpu() {
  if (gpuFailed) return null;
  if (shared && !shared.gl.isContextLost()) return shared;
  try {
    const canvas = document.createElement('canvas');
    canvas.width = 256;
    canvas.height = 256;
    const opts = {
      alpha: true,
      antialias: false, // shader performs exact analytical SDF sub-pixel AA
      depth: false,
      stencil: false,
      premultipliedAlpha: true,
      preserveDrawingBuffer: false,
      powerPreference: 'high-performance',
    };
    let isWebGL2 = true;
    let gl = canvas.getContext('webgl2', opts);
    if (!gl) {
      isWebGL2 = false;
      gl = canvas.getContext('webgl', opts) || canvas.getContext('experimental-webgl', opts);
    }
    if (!gl) {
      gpuFailed = true;
      return null;
    }

    canvas.addEventListener('webglcontextlost', (e) => {
      e.preventDefault();
      shared = null;
    });
    canvas.addEventListener('webglcontextrestored', () => {
      shared = null;
      scheduleLoop();
    });

    const vs = compile(gl, gl.VERTEX_SHADER, isWebGL2 ? VERT_300 : VERT_100);
    const fs = compile(gl, gl.FRAGMENT_SHADER, isWebGL2 ? CLEAN_FRAG_300 : FRAG_100);
    const prog = gl.createProgram();
    gl.attachShader(prog, vs);
    gl.attachShader(prog, fs);
    gl.linkProgram(prog);
    gl.deleteShader(vs);
    gl.deleteShader(fs);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) {
      throw new Error(gl.getProgramInfoLog(prog) || 'program link failed');
    }
    gl.useProgram(prog);

    let vbo = null;
    if (!isWebGL2) {
      vbo = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, vbo);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
      const loc = gl.getAttribLocation(prog, 'aPos');
      gl.enableVertexAttribArray(loc);
      gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
    }

    let rendererName = isWebGL2 ? 'WebGL2 Hardware Shader' : 'WebGL1 Hardware Shader';
    try {
      const dbg = gl.getExtension('WEBGL_debug_renderer_info');
      if (dbg) {
        const r = gl.getParameter(dbg.UNMASKED_RENDERER_WEBGL);
        if (r) rendererName = (isWebGL2 ? 'WebGL2 · ' : 'WebGL · ') + r;
      }
    } catch {}

    shared = {
      canvas,
      gl,
      isWebGL2,
      prog,
      vbo,
      rendererName,
      u: {
        uTime: gl.getUniformLocation(prog, 'uTime'),
        uRes: gl.getUniformLocation(prog, 'uRes'),
        uLevel: gl.getUniformLocation(prog, 'uLevel'),
        uBlink: gl.getUniformLocation(prog, 'uBlink'),
        uGaze: gl.getUniformLocation(prog, 'uGaze'),
        uGlow: gl.getUniformLocation(prog, 'uGlow'),
        uTapAge: gl.getUniformLocation(prog, 'uTapAge'),
        uW1: gl.getUniformLocation(prog, 'uW1'),
        uW2: gl.getUniformLocation(prog, 'uW2'),
      },
    };
    return shared;
  } catch (e) {
    console.info('Muse Core GPU fallback:', e && e.message);
    gpuFailed = true;
    return null;
  }
}

export function gpuShaderAvailable() {
  return !!ensureGpu();
}

export function webglRendererInfo() {
  const g = ensureGpu();
  return g ? g.rendererName : '';
}

const STATE_IDX = { listening: 0, thinking: 1, acting: 2, speaking: 3, asking: 4, happy: 5, error: 6, idle: 7 };

function stepInstance(inst, nowSec, dt) {
  const targetIdx = STATE_IDX[inst.state] != null ? STATE_IDX[inst.state] : 7;
  const k = 1 - Math.exp(-dt * 11.5); // silky 90ms exponential state blend
  for (let i = 0; i < 8; i++) {
    const goal = i === targetIdx ? 1 : 0;
    inst.weights[i] += (goal - inst.weights[i]) * k;
  }
  const lvlGoal = Math.max(0, Math.min(1, (+inst.level || 0) / 100));
  inst.smoothLevel += (lvlGoal - inst.smoothLevel) * (1 - Math.exp(-dt * 18));

  // Natural procedural blink
  if (nowSec >= inst.nextBlink) {
    inst.blinkStart = nowSec;
    inst.nextBlink = nowSec + (Math.random() < 0.16 ? 0.26 : 2.3 + Math.random() * 3.4);
  }
  const blinkElapsed = nowSec - inst.blinkStart;
  const blink = blinkElapsed >= 0 && blinkElapsed < 0.14
    ? Math.sin((blinkElapsed / 0.14) * Math.PI)
    : 0;

  // Natural micro-saccade gaze
  if (nowSec >= inst.nextGlance) {
    const r = Math.random();
    inst.gazeGoal = r < 0.46 ? [0, 0] : r < 0.66 ? [-0.75, 0.15] : r < 0.86 ? [0.8, -0.25] : [0.15, 0.55];
    inst.nextGlance = nowSec + 1.9 + Math.random() * 2.7;
  }
  const gk = 1 - Math.exp(-dt * 7.5);
  inst.gaze[0] += (inst.gazeGoal[0] - inst.gaze[0]) * gk;
  inst.gaze[1] += (inst.gazeGoal[1] - inst.gaze[1]) * gk;

  const tapAge = inst.tapAt ? Math.min(1, (nowSec - inst.tapAt) / 0.55) : 1;
  return { blink, tapAge };
}

function renderAll(ts) {
  rafId = 0;
  if (document.hidden || !instances.size) return;
  const gpu = ensureGpu();
  if (!gpu) return;

  const nowSec = ts * 0.001;
  const dt = lastFrameTs ? Math.min(0.08, Math.max(0.001, (ts - lastFrameTs) * 0.001)) : 0.016;
  lastFrameTs = ts;

  const dpr = Math.min(window.devicePixelRatio || 2, 3);
  const { gl, canvas: glCanvas, u } = gpu;
  let anyActive = false;
  let anyHighMotion = false;

  instances.forEach((inst) => {
    if (!inst.visible || !inst.canvas || !inst.ctx2d) return;
    anyActive = true;
    if (inst.state !== 'idle' || inst.smoothLevel > 0.02) anyHighMotion = true;

    const px = Math.max(48, Math.min(420, Math.round(inst.size * dpr)));
    if (inst.canvas.width !== px || inst.canvas.height !== px) {
      inst.canvas.width = px;
      inst.canvas.height = px;
    }
    if (glCanvas.width < px || glCanvas.height < px) {
      glCanvas.width = Math.max(glCanvas.width, px);
      glCanvas.height = Math.max(glCanvas.height, px);
    }

    const { blink, tapAge } = stepInstance(inst, nowSec + inst.phaseOffset, dt);
    const w = inst.weights;

    gl.viewport(0, 0, px, px);
    gl.useProgram(gpu.prog);
    gl.uniform1f(u.uTime, nowSec + inst.phaseOffset);
    gl.uniform1f(u.uRes, px);
    gl.uniform1f(u.uLevel, inst.smoothLevel);
    gl.uniform1f(u.uBlink, blink);
    gl.uniform2f(u.uGaze, inst.gaze[0], inst.gaze[1]);
    gl.uniform1f(u.uGlow, inst.glow ? 1.0 : 0.0);
    gl.uniform1f(u.uTapAge, tapAge);
    gl.uniform4f(u.uW1, w[0], w[1], w[2], w[3]);
    gl.uniform4f(u.uW2, w[4], w[5], w[6], w[7]);
    gl.drawArrays(gl.TRIANGLES, 0, 3);

    // WebGL viewport (0,0) is bottom-left of glCanvas -> source Y is glCanvas.height - px
    inst.ctx2d.clearRect(0, 0, px, px);
    inst.ctx2d.drawImage(glCanvas, 0, glCanvas.height - px, px, px, 0, 0, px, px);
  });

  if (!anyActive) return;
  // Run at full native 90Hz / 120Hz display VSync whenever active, and gentle VSync when resting
  if (anyHighMotion) {
    scheduleLoop();
  } else {
    rafId = requestAnimationFrame(renderAll);
  }
}

function scheduleLoop() {
  if (!rafId && !document.hidden && instances.size) {
    rafId = requestAnimationFrame(renderAll);
  }
}

if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) {
      lastFrameTs = 0;
      scheduleLoop();
    }
  });
}

export function mountGlCore(canvas, initial) {
  if (!canvas || !ensureGpu()) return null;
  const ctx2d = canvas.getContext('2d');
  if (!ctx2d) return null;

  const idx = STATE_IDX[initial.state] != null ? STATE_IDX[initial.state] : 7;
  const weights = [0, 0, 0, 0, 0, 0, 0, 0];
  weights[idx] = 1;

  const inst = {
    canvas,
    ctx2d,
    visible: true,
    state: initial.state || 'idle',
    level: initial.level || 0,
    smoothLevel: Math.max(0, Math.min(1, (+initial.level || 0) / 100)),
    size: initial.size || 100,
    glow: initial.glow !== false,
    weights,
    phaseOffset: (instances.size * 0.73) % 5,
    nextBlink: performance.now() * 0.001 + 1.2 + Math.random() * 1.8,
    blinkStart: -10,
    nextGlance: performance.now() * 0.001 + 2.0,
    gaze: [0, 0],
    gazeGoal: [0, 0],
    tapAt: 0,
  };

  let io = null;
  if (typeof IntersectionObserver !== 'undefined') {
    io = new IntersectionObserver((entries) => {
      for (const e of entries) inst.visible = e.isIntersecting;
      if (inst.visible) scheduleLoop();
    });
    io.observe(canvas);
  }

  instances.add(inst);
  scheduleLoop();

  return {
    update(next) {
      if (next.state !== undefined) inst.state = next.state;
      if (next.level !== undefined) inst.level = next.level;
      if (next.size !== undefined) inst.size = next.size;
      if (next.glow !== undefined) inst.glow = next.glow;
      scheduleLoop();
    },
    pulseTap() {
      inst.tapAt = performance.now() * 0.001;
      scheduleLoop();
    },
    destroy() {
      if (io) io.disconnect();
      instances.delete(inst);
      if (!instances.size && rafId) {
        cancelAnimationFrame(rafId);
        rafId = 0;
      }
    },
  };
}
