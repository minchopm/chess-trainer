import { gameLighting } from '../../web/src/app/board/game-lighting';
import { Board3D } from '../../web/src/app/board/scene3d';
import { DEFAULT_CONFIG, type Carving } from '../../web/src/app/board/config';

type ValueBadge = { text: string; color: string };
type Board = {fen:string, flip:boolean, coordinates:boolean, carving:Carving, last?:{from:string,to:string},
  movable:string[], labels:Record<string,ValueBadge>, dots:string[], captures?:string[], premoves?:string[], selected?:string,
  rings:{square:string,color:string}[], arrows:{from:string,to:string,color:string}[]};

const board = document.querySelector<HTMLCanvasElement>('#board')!;
const marks = document.querySelector<HTMLCanvasElement>('#marks')!;
const ctx = marks.getContext('2d')!;
let state: Board | undefined;
let scene: Board3D;

function drawValue(square: string, badge: ValueBadge) {
  const { x, y, pixelsPerSquare } = scene.screenPoint(square, .23);
  // Match the visible face of the SceneKit plate, including its eight-pixel inset on the 264 × 136 texture.
  const width = pixelsPerSquare * .92 * 248 / 264;
  const height = pixelsPerSquare * .46 * 120 / 136;
  const radius = height / 2;
  const end = (width - height) / 2;
  ctx.save();
  ctx.beginPath();
  ctx.arc(x + end, y, radius, -Math.PI / 2, Math.PI / 2);
  ctx.arc(x - end, y, radius, Math.PI / 2, 1.5 * Math.PI);
  ctx.closePath();
  ctx.shadowColor = 'rgba(0,0,0,.55)';
  ctx.shadowBlur = height / 12;
  ctx.globalAlpha = .96;
  ctx.fillStyle = badge.color;
  ctx.fill();
  ctx.globalAlpha = 1;
  ctx.shadowBlur = 0;
  ctx.strokeStyle = 'rgba(255,250,240,.3)';
  ctx.lineWidth = height * 3 / 120;
  ctx.stroke();
  ctx.fillStyle = '#fff';
  ctx.font = `bold ${height * 62 / 120}px monospace`;
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText(badge.text, x, y, width * .92);
  ctx.restore();
}

function annotate() {
  ctx.clearRect(0, 0, board.clientWidth, board.clientHeight);
  if (!state) return;
  const radius = Math.max(4, board.clientWidth / 56);
  ctx.lineWidth = radius * .42;
  for (const mark of state.rings) {
    const {x,y} = scene.screenPoint(mark.square);
    ctx.strokeStyle = mark.color;
    ctx.beginPath(); ctx.arc(x, y, radius * 1.9, 0, 2*Math.PI); ctx.stroke();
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
  for (const [square, badge] of Object.entries(state.labels)) drawValue(square, badge);
}
function render(next: Board) {
  state = next;
  const size = board.clientWidth;
  if (!size) return;
  scene.resize(size, size);
  if (marks.width !== board.width || marks.height !== board.height) {
    marks.width = board.width;
    marks.height = board.height;
  }
  const scale = marks.width / size;
  ctx.setTransform(scale, 0, 0, scale, 0, 0);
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
