import { Board3D } from '../../web/src/app/board/scene3d';
import type { Carving } from '../../web/src/app/board/config';
import { GAMES } from '../../web/src/app/three/games';

const canvas = document.querySelector('canvas')!;
const carving = new URL(location.href).searchParams.get('carving') as Carving;
try {
  const stage = new Board3D(canvas);
  function sizeToViewport() {
    // Android WebView reports the correct innerHeight while percentage and vh
    // heights can both resolve to zero inside an oversized Compose AndroidView.
    const width = Math.max(1, window.innerWidth);
    const height = Math.max(1, window.innerHeight);
    for (const element of [document.documentElement, document.body, canvas]) {
      element.style.width = width + 'px';
      element.style.height = height + 'px';
    }
    stage.resize(width, height);
    stage.frameTitle();
  }
  sizeToViewport();
  const board = stage.mountTitle(carving);
  let active = false, still = true, released = false;
  let frame = 0, previous = 0, elapsed = 0;
  let game = 0, ply = 0, delay = 2.4;

  function caption() {
    const {white, black, event, year, result} = GAMES[game];
    const query = new URLSearchParams({white, black, event, year: String(year), result});
    location.href = 'brassmenu://caption?' + query;
  }

  function tick(now: number) {
    frame = 0;
    if (!active || still || released) return;
    frame = requestAnimationFrame(tick);
    if (now - previous < 1000 / 25) return;
    const delta = Math.min((now - previous) / 1000, .1);
    previous = now;
    elapsed += delta;
    board.update(delta);
    if (board.idle && (delay -= delta) <= 0) {
      const line = GAMES[game].plies;
      if (ply === line.length) {
        game = (game + 1) % GAMES.length;
        ply = 0;
        delay = 2.4;
        board.reset();
        caption();
      } else {
        board.play(line[ply++]);
        delay = ply === line.length ? 4.6 : .72;
      }
    }
    stage.drawTitle(elapsed);
  }

  window.addEventListener('resize', sizeToViewport);
  function release() {
    if (released) return;
    released = true;
    cancelAnimationFrame(frame);
    window.removeEventListener('resize', sizeToViewport);
    stage.dispose();
  }
  function update(visible: boolean, reduced: boolean) {
    if (released) return;
    active = visible;
    still = reduced;
    if (active && !still && !frame) {
      previous = performance.now();
      frame = requestAnimationFrame(tick);
    } else if (!active || still) {
      cancelAnimationFrame(frame);
      frame = 0;
    }
  }
  Object.assign(window, {updateMenu: update, releaseMenu: release});
  window.addEventListener('pagehide', release, {once: true});
  canvas.addEventListener('webglcontextlost', () => { release(); location.href = 'brassmenu://fallback'; });
  caption();
} catch (e) {
  console.error(String(e));
  location.href = 'brassmenu://fallback';
}
