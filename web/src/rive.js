// The Rive adapter for Mo, built as its own script (mascot-rive.js) and
// loaded only when a mascot.riv was bundled. Everything is local: the wasm
// is read from ./rive.wasm, never from a CDN.
//
// Contract (docs/mascot.md): state machine "Mo" with inputs
//   State  number  0 idle, 1 listening, 2 thinking, 3 acting, 4 speaking, 5 asking, 6 happy, 7 error
//   Level  number  0..100 (microphone level while listening)
//   Tap    trigger fired when Mo taps something (acting)
import { Rive, RuntimeLoader, Layout, Fit, Alignment } from '@rive-app/canvas';

let wasm = null;
function loadWasm() {
  if (!wasm) {
    wasm = fetch('./rive.wasm').then((r) => {
      if (!r.ok) throw new Error('rive.wasm missing');
      return r.arrayBuffer();
    }).then((buf) => {
      RuntimeLoader.setWasmBinary(buf);
      RuntimeLoader.setWasmFallbackUrl(null);
      try { RuntimeLoader.setWasmThreadsUrl(null); } catch {}
      try { RuntimeLoader.setReplayWorker(false); } catch {}
    });
  }
  return wasm;
}

window.MoRive = {
  create(canvas, buffer, onReady, onFail) {
    let r = null, dead = false, inputs = {};
    const api = {
      set(name, v) { const i = inputs[name]; if (i) i.value = v; },
      fire(name) { const i = inputs[name]; if (i && i.fire) i.fire(); },
      destroy() { dead = true; try { r && r.cleanup(); } catch {} r = null; },
    };
    loadWasm().then(() => {
      if (dead) return;
      r = new Rive({
        buffer, canvas, autoplay: true, stateMachines: 'Mo',
        layout: new Layout({ fit: Fit.Contain, alignment: Alignment.Center }),
        onLoad: () => {
          if (dead) return;
          r.resizeDrawingSurfaceToCanvas();
          for (const i of r.stateMachineInputs('Mo') || []) inputs[i.name] = i;
          onReady && onReady();
        },
        onLoadError: () => onFail && onFail(),
      });
    }).catch((e) => { console.warn('Mo Rive:', e); onFail && onFail(); });
    return api;
  },
};
