import { gameLighting } from '../../web/src/app/board/game-lighting';
import { Board3D } from '../../web/src/app/board/scene3d';
import { DEFAULT_CONFIG, type Carving } from '../../web/src/app/board/config';

type Board = {fen:string, flip:boolean, coordinates:boolean, carving:Carving, last?:{from:string,to:string},
  movable:string[], labels:Record<string,string>, dots:string[], captures?:string[], premoves?:string[], selected?:string,
  rings:{square:string,color:string}[], arrows:{from:string,to:string,color:string}[]};

const board = document.querySelector<HTMLCanvasElement>('#board')!;
const marks = document.querySelector<HTMLCanvasElement>('#marks')!;
const ctx = marks.getContext('2d')!;
let state: Board | undefined;
let scene: Board3D;
function annotate() {
  ctx.clearRect(0, 0, marks.width, marks.height);
  if (!state) return;
  const radius = Math.max(4, marks.width / 56);
  ctx.lineWidth = radius * .42;
  for (const mark of state.rings) {
    const {x,y} = scene.screenPoint(mark.square);
    ctx.strokeStyle = mark.color;
    ctx.beginPath(); ctx.arc(x, y, radius * 1.9, 0, 2*Math.PI); ctx.stroke();
  }
  ctx.font = `bold ${Math.max(10, marks.width / 42)}px sans-serif`;
  ctx.textAlign = 'center';
  for (const [square,label] of Object.entries(state.labels)) {
    const {x,y} = scene.screenPoint(square);
    const width = ctx.measureText(label).width + 4;
    ctx.fillStyle = '#14171e'; ctx.fillRect(x-width/2, y-radius, width, radius*2.5);
    ctx.fillStyle = '#f4e6d2'; ctx.fillText(label, x, y+radius);
  }
  for (const arrow of state.arrows) {
    ctx.strokeStyle = ctx.fillStyle = arrow.color;
    const a = scene.screenPoint(arrow.from), b = scene.screenPoint(arrow.to);
    const angle = Math.atan2(b.y-a.y,b.x-a.x);
    ctx.beginPath(); ctx.moveTo(a.x,a.y); ctx.lineTo(b.x,b.y); ctx.stroke();
    ctx.beginPath(); ctx.moveTo(b.x,b.y);
    for (const d of [-.5,.5]) ctx.lineTo(b.x-2*radius*Math.cos(angle+d),b.y-2*radius*Math.sin(angle+d));
    ctx.closePath(); ctx.fill();
  }
}
function render(next: Board) {
  state = next;
  marks.width = board.clientWidth; marks.height = board.clientWidth;
  scene.resize(marks.width, marks.height);
  scene.setMoveIndicators(next.selected, next.premoves ?? [], next.dots, next.captures ?? []);
  scene.show(next, {...DEFAULT_CONFIG, carving:next.carving, coordinates:next.coordinates});
  annotate();
}
try {
  scene = new Board3D(board, annotate, s => state?.movable.includes(s) ?? false, gameLighting);
  Object.assign(window, { updateBoard: render });
  new ResizeObserver(() => { if (state) render(state); }).observe(board);
  let down: { event: PointerEvent; square: string | null } | undefined;
  board.addEventListener('pointerdown', e => {
    if (!e.isPrimary) return;
    board.setPointerCapture(e.pointerId);
    down = { event: e, square: scene.squareAt(e.clientX, e.clientY) };
  });
  board.addEventListener('pointerup', e => {
    if (!down || e.pointerId !== down.event.pointerId) return;
    const origin = down.square;
    const dragged = Math.hypot(e.clientX - down.event.clientX, e.clientY - down.event.clientY) >= 7;
    const target = scene.squareAt(e.clientX, e.clientY);
    down = undefined;
    if (!target || !origin || (dragged && !state?.movable.includes(origin))) return;
    location.href = origin === target
      ? 'brassboard://square/' + target
      : 'brassboard://move/' + origin + '/' + target;
  });
  board.addEventListener('pointercancel', () => {down=undefined;});
} catch (error) {
  console.error(String(error));
  location.href = 'brassboard://fallback';
}
