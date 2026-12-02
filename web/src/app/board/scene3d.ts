import {
  ACESFilmicToneMapping,
  AmbientLight,
  BoxGeometry,
  BufferGeometry,
  CanvasTexture,
  Color,
  DirectionalLight,
  EquirectangularReflectionMapping,
  Fog,
  Group,
  Material,
  Mesh,
  MeshBasicMaterial,
  MeshPhysicalMaterial,
  MeshStandardMaterial,
  Object3D,
  PCFShadowMap,
  PerspectiveCamera,
  PlaneGeometry,
  Plane,
  Raycaster,
  Vector2,
  PMREMGenerator,
  Scene,
  ShadowMaterial,
  SpotLight,
  SRGBColorSpace,
  Texture,
  Vector3,
  WebGLRenderer,
} from 'three';

import { RoundedBoxGeometry } from 'three/examples/jsm/geometries/RoundedBoxGeometry.js';

import { boardTexture, Canvas2D, scratch } from '../three/board';
import { PlayingBoard, squareToPosition } from '../three/board-play';
import { buildParlourGeometries, PARLOUR_HEIGHT } from '../three/parlour-set';
import { buildPieceGeometries, buildPlainRoyal, PieceKind } from '../three/pieces';
import { BoardConfig, Carving } from './config';
import type { Position2D } from './draw2d';
import type { gameLighting } from './game-lighting';
import { letters, parlourRoom } from './parlour';

const KINDS: Record<string, PieceKind> = { k: 'king', q: 'queen', r: 'rook', b: 'bishop', n: 'knight', p: 'pawn' };

/** A room a set is shown in: what stands in it, what lights it, and how much of it the camera must keep. */
interface Room {
  readonly group: Group;
  readonly lights: Object3D[];
  readonly environment: Texture;
  readonly environmentIntensity: number;
  readonly fog: Fog | null;
  /** What the room clears to; the theatre leaves it to the page. */
  readonly background: Color | null;
  /** The files and ranks round the squares, switched with the reader's Coordinates. */
  readonly coordinates: Mesh;
  /**
   * What the camera must keep in frame: the plinth's or the frame's half-width,
   * its top and bottom, and the tallest piece of the set that stands in it.
   */
  readonly bounds: { readonly half: number; readonly top: number; readonly bottom: number; readonly pieces: number };
}

/** A set: one geometry per kind, and what each side is made of. */
interface Turned {
  readonly geometries: Record<PieceKind, BufferGeometry>;
  readonly light: Material[];
  readonly dark: Material[];
}

/**
 * The round board, for one position: LiveBoard's room, holding still.
 *
 * Built from the reader's settings the way the app builds its scene from the
 * player's — and from the same settings the app reads for it, which is one:
 * the set. In the app the flat board's squares, stains and light tones stop
 * at the flat board; in the round the board is the room's own, and the set
 * decides the room. So it is here. Nothing is downloaded for it that the flat
 * board did not already need, which is nothing at all, and it renders when
 * something changes and not otherwise: a page of text with a board in it has
 * no business spinning a GPU at sixty frames a second.
 */
export class Board3D {
  private readonly renderer: WebGLRenderer;
  private readonly scene = new Scene();
  // The app's lens, which never changes — OrbitCamera.fieldOfView. The camera
  // moves instead, so every size of board sees the same perspective.
  private readonly camera = new PerspectiveCamera(52, 1, 0.1, 120);
  private readonly white: Mesh[] = [];
  private readonly black: Mesh[] = [];
  private readonly marks: Mesh[] = [];
  private readonly disposables: { dispose(): void }[] = [];

  private readonly effects?: ReturnType<typeof gameLighting>;
  private readonly playable: boolean;
  private readonly theatre: Room;
  private readonly banded: Turned;
  private readonly plain: Turned;
  private tallGeometries?: ReturnType<typeof buildParlourGeometries>;
  private bronze?: Turned;
  /** The walnut set and its room: a table, a frame and a lamp, built the first time somebody asks for them. */
  private parlour: { room: Room; set: Turned } | null = null;
  private room: Room | null = null;
  private turned: Turned | null = null;

  /** Where the camera stands, round the board and above it. */
  private azimuth = 0;
  private elevation = 0.95;
  private flip = false;
  private frame = 0;
  private size = { width: 0, height: 0 };

  constructor(
    private readonly canvas: HTMLCanvasElement,
    private readonly afterDraw?: () => void,
    private readonly canMoveFrom?: (square: string) => boolean,
    createGameLighting?: typeof gameLighting,
  ) {
    this.playable = createGameLighting !== undefined;
    this.renderer = new WebGLRenderer({ canvas, antialias: true, alpha: true });
    this.renderer.setPixelRatio(Math.min(2, window.devicePixelRatio || 1));
    this.renderer.toneMapping = ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = Board3D.exposure;
    this.renderer.shadowMap.enabled = true;
    this.renderer.shadowMap.type = PCFShadowMap;

    this.theatre = this.buildTheatre();

    const geometries = buildPieceGeometries();
    const ivory = new MeshPhysicalMaterial({
      color: new Color(this.playable ? 0xe7d2ab : 0xe8dcc0),
      roughness: 0.36,
      clearcoat: 0.55,
      clearcoatRoughness: 0.3,
      sheen: this.playable ? 0 : 0.35,
      sheenColor: new Color(0xfff4dd),
    });
    const ebony = new MeshPhysicalMaterial({
      color: new Color(0x14161c),
      roughness: 0.3,
      metalness: 0.08,
      clearcoat: 0.75,
      clearcoatRoughness: 0.18,
    });
    const brass = new MeshPhysicalMaterial({ color: new Color(0xd9ac61), roughness: 0.28, metalness: 0.78 });
    // The plain set is the banded one without its brass — the same turning,
    // and nothing on it — so the trim's draw range is simply not drawn.
    const bare = new MeshBasicMaterial({ visible: false });
    this.banded = { geometries, light: [ivory, brass], dark: [ebony, brass] };
    this.plain = { geometries, light: [ivory, bare], dark: [ebony, bare] };
    if (this.playable) {
      const king = buildPlainRoyal('king'), queen = buildPlainRoyal('queen');
      const boxwood = ivory.clone(), darkWood = ebony.clone();
      boxwood.color.setHex(0xe6dfcd);
      darkWood.color.setHex(0x11131a);
      this.plain = { geometries: { ...geometries, king, queen }, light: [boxwood, bare], dark: [darkWood, bare] };
      this.disposables.push(king, queen, boxwood, darkWood);
    }
    this.disposables.push(ivory, ebony, brass, bare, ...Object.values(geometries));

    // Sixteen of each side: no position has more, and a promoted piece is a
    // pawn's mesh wearing another geometry.
    for (let i = 0; i < 16; i++) {
      this.white.push(this.piece());
      this.black.push(this.piece());
    }

    const markGeometry = new PlaneGeometry(0.96, 0.96);
    const markMaterial = new MeshBasicMaterial({
      color: 0xd6a95f, transparent: true, opacity: 0.24, depthWrite: false, toneMapped: false,
    });
    for (let i = 0; i < 2; i++) {
      const mark = new Mesh(markGeometry, markMaterial);
      mark.rotation.x = -Math.PI / 2;
      mark.renderOrder = 10;
      mark.visible = false;
      this.marks.push(mark);
      this.scene.add(mark);
    }
    this.disposables.push(markMaterial, markGeometry);

    this.effects = createGameLighting?.(this.renderer, this.scene, this.camera);
    if (this.effects) this.disposables.push(this.effects);
    this.dragToTurn();
  }

  private titleEye?: Vector3;

  /** Uses the same room and carvings as the interactive board, with the title sequence's moving pieces. */
  mountTitle(carving: Carving): PlayingBoard {
    this.renderer.setPixelRatio(Math.min(1.35, window.devicePixelRatio || 1));
    this.dress(carving);
    this.room!.coordinates.visible = false;
    const set = this.turned!;
    const play = new PlayingBoard(set.geometries, {
      ivory: set.light[0], ebony: set.dark[0], ivoryLit: set.light[0], ebonyLit: set.dark[0],
      brass: set.light[1] ?? set.light[0], brassLit: set.light[1] ?? set.light[0],
    });
    this.scene.add(play.group);
    this.azimuth = -0.72;
    this.elevation = 0.66;
    this.titleEye = new Vector3();
    this.frameTitle();
    return play;
  }

  frameTitle(): void {
    if (this.titleEye) this.render();
  }

  drawTitle(seconds: number): void {
    if (!this.titleEye) return;
    this.camera.position.copy(this.titleEye);
    this.camera.position.x += Math.sin(seconds * .42) * .055;
    this.camera.position.y += Math.sin(seconds * .31 + 1.2) * .0385;
    this.camera.position.z += Math.cos(seconds * .36) * .055;
    this.camera.lookAt(Board3D.target);
    this.renderer.render(this.scene, this.camera);
  }

  /** Set the position and the set, and draw it. */
  show(position: Position2D, config: BoardConfig): void {
    this.dress(config.carving);
    this.room!.coordinates.visible = config.coordinates;

    if (!!position.flip !== this.flip || this.frame === 0) {
      this.flip = !!position.flip;
      this.azimuth = this.flip ? Math.PI : 0;
    }

    const set = this.turned!;
    const rows = position.fen.split(' ')[0].split('/');
    let w = 0;
    let b = 0;
    for (const mesh of [...this.white, ...this.black]) mesh.visible = false;
    for (let r = 0; r < 8; r++) {
      let file = 0;
      for (const ch of rows[r] ?? '') {
        if (/\d/.test(ch)) {
          file += Number(ch);
          continue;
        }
        const isWhite = ch === ch.toUpperCase();
        const mesh = isWhite ? this.white[w++] : this.black[b++];
        if (mesh) {
          mesh.geometry = set.geometries[KINDS[ch.toLowerCase()]];
          mesh.material = isWhite ? set.light : set.dark;
          squareToPosition(String.fromCharCode(97 + file) + (8 - r), mesh.position);
          // Knights face the other side, as the title board sets them.
          mesh.rotation.y = isWhite ? Math.PI : 0;
          mesh.visible = true;
        }
        file++;
      }
    }

    const squares = position.last ? [position.last.from, position.last.to] : [];
    this.marks.forEach((mark, i) => {
      mark.visible = !!squares[i];
      if (squares[i]) squareToPosition(squares[i], mark.position).setY(0.004);
    });
    this.render();
  }

  /** The drawing buffer's size; the next `show` draws at it. */
  resize(width: number, height: number): void {
    if (width === this.size.width && height === this.size.height) return;
    this.size = { width, height };
    this.renderer.setSize(width, height, false);
    this.effects?.resize(width, height);
    this.camera.aspect = width / height;
  }

  screenPoint(square: string, height = 0): { x: number; y: number; pixelsPerSquare: number } {
    const p = squareToPosition(square).setY(height).applyMatrix4(this.camera.matrixWorldInverse);
    // Project one camera-facing board unit at the same depth as this square.
    const pixelsPerSquare = this.size.height * this.camera.projectionMatrix.elements[5] / (-2 * p.z);
    p.applyMatrix4(this.camera.projectionMatrix);
    return { x: (p.x + 1) * this.size.width / 2, y: (1 - p.y) * this.size.height / 2, pixelsPerSquare };
  }

  /** Board-space artwork follows the camera and is occluded by the pieces. */
  private moveOverlay?: { canvas: HTMLCanvasElement; texture: CanvasTexture; signature: string };

  setMoveIndicators(selected: string | undefined, premoves: string[], dots: string[], captures: string[]): void {
    const cell = 128;
    if (!this.moveOverlay) {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = cell * 8;
      const texture = new CanvasTexture(canvas);
      texture.colorSpace = SRGBColorSpace;
      const material = new MeshStandardMaterial({
        map: texture, roughness: 0.8, transparent: true, depthWrite: false,
      });
      const geometry = new PlaneGeometry(8, 8);
      const overlay = new Mesh(geometry, material);
      overlay.rotation.x = -Math.PI / 2;
      overlay.position.y = 0.009;
      overlay.renderOrder = 11;
      overlay.receiveShadow = true;
      this.scene.add(overlay);
      this.disposables.push(geometry, material, texture);
      this.moveOverlay = { canvas, texture, signature: '' };
    }
    const signature = [selected, premoves.join(), dots.join(), captures.join()].join('|');
    if (signature === this.moveOverlay.signature) return;
    this.moveOverlay.signature = signature;
    const { canvas, texture } = this.moveOverlay;
    const ctx = canvas.getContext('2d')!;
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    function at(square: string, draw: () => void) {
      ctx.save();
      ctx.translate((square.charCodeAt(0) - 97 + 0.5) * cell, (8.5 - Number(square[1])) * cell);
      ctx.scale(cell, cell);
      draw();
      ctx.restore();
    }
    function tint(square: string, colour: string) {
      at(square, () => {
        ctx.fillStyle = colour;
        ctx.fillRect(-0.48, -0.48, 0.96, 0.96);
      });
    }
    for (const square of premoves) tint(square, 'rgba(91,155,213,.55)');
    if (selected) tint(selected, 'rgba(217,164,65,.52)');
    for (const square of [...dots, ...captures]) {
      at(square, () => {
        const ring = captures.includes(square);
        for (const rim of [true, false]) {
          const colour = rim ? 'rgba(20,22,28,.72)' : 'rgba(242,210,150,.95)';
          ctx.beginPath();
          ctx.arc(0, 0, ring ? .405 : rim ? .17 : .13, 0, Math.PI * 2);
          if (ring) {
            ctx.lineWidth = rim ? .115 : .068;
            ctx.strokeStyle = colour;
            ctx.stroke();
          } else {
            ctx.fillStyle = colour;
            ctx.fill();
          }
        }
      });
    }
    texture.needsUpdate = true;
  }

  squareAt(x: number, y: number): string | null {
    const ray = new Raycaster();
    ray.setFromCamera(new Vector2(2 * x / this.size.width - 1, 1 - 2 * y / this.size.height), this.camera);
    const hit = ray.ray.intersectPlane(new Plane(new Vector3(0, 1, 0), 0), new Vector3());
    if (!hit) return null;
    const file = Math.floor(hit.x + 4), rank = Math.floor(4 - hit.z);
    if (file < 0 || file > 7 || rank < 0 || rank > 7) return null;
    return String.fromCharCode(97 + file) + (rank + 1);
  }

  dispose(): void {
    for (const item of this.disposables) item.dispose();
    this.renderer.dispose();
  }

  /**
   * The room and the set for this carving — Carving.style and
   * PieceStyle.dressing: the board follows the set rather than being a second
   * thing to choose, because the walnut set in the black room reads as a
   * different game and the brass has nothing to catch under a lamp.
   */
  private dress(carving: Carving): void {
    let room = this.theatre;
    let set = carving === 'banded' ? this.banded : this.plain;
    if (carving === 'parlour') {
      this.parlour ??= this.buildParlour();
      ({ room, set } = this.parlour);
    } else if (carving === 'bronze') {
      if (!this.bronze) {
        const metal = (color: number) => new MeshPhysicalMaterial({
          color, metalness: 0.78, roughness: 0.32, clearcoat: 0.10, clearcoatRoughness: 0.35,
        });
        const light = metal(0xd4a65a), dark = metal(0x684331);
        this.disposables.push(light, dark);
        this.bronze = { geometries: this.tallSet(), light: [light], dark: [dark] };
      }
      set = this.bronze;
    }
    this.turned = set;
    if (room === this.room) return;
    if (this.room) {
      this.scene.remove(this.room.group, ...this.room.lights);
    }
    this.room = room;
    this.scene.add(room.group, ...room.lights);
    this.scene.environment = room.environment;
    this.scene.environmentIntensity = room.environmentIntensity;
    this.scene.fog = room.fog;
    this.scene.background = room.background;
  }

  private tallSet(): ReturnType<typeof buildParlourGeometries> {
    if (!this.tallGeometries) {
      this.tallGeometries = buildParlourGeometries();
      this.disposables.push(...Object.values(this.tallGeometries));
    }
    return this.tallGeometries;
  }

  private buildParlour(): { room: Room; set: Turned } {
    const parlour = parlourRoom(this.renderer);
    const geometries = this.tallSet();
    this.disposables.push(parlour);
    return {
      room: {
        ...parlour,
        bounds: { ...parlour.bounds, pieces: PARLOUR_HEIGHT },
      },
      // One group per piece: no brass anywhere on it.
      set: { geometries, light: [parlour.light], dark: [parlour.dark] },
    };
  }

  private render(): void {
    this.frame++;
    const { distance, shift } = this.fit();
    this.place(distance);
    this.titleEye?.copy(this.camera.position);
    // The lens moved rather than the camera turned: the fitted board is centred
    // in the frame without changing the angle it is seen from.
    this.camera.updateProjectionMatrix();
    this.camera.projectionMatrix.elements[8] = shift.x;
    this.camera.projectionMatrix.elements[9] = shift.y;
    this.camera.projectionMatrixInverse.copy(this.camera.projectionMatrix).invert();
    if (this.effects) this.effects.draw(this.room !== this.theatre);
    else this.renderer.render(this.scene, this.camera);
    this.afterDraw?.();
  }

  private place(distance: number): void {
    const target = Board3D.target;
    this.camera.position.set(
      target.x + Math.sin(this.azimuth) * Math.cos(this.elevation) * distance,
      target.y + Math.sin(this.elevation) * distance,
      target.z + Math.cos(this.azimuth) * Math.cos(this.elevation) * distance,
    );
    if (this.playable) {
      this.camera.up.set(-Math.sin(this.elevation) * Math.sin(this.azimuth), Math.cos(this.elevation),
        -Math.sin(this.elevation) * Math.cos(this.azimuth));
    }
    this.camera.lookAt(target);
    this.camera.updateMatrixWorld();
  }

  /**
   * OrbitCamera.reframe: the distance solved by halving, not estimated — the
   * near corner projects far larger than the far one and the answer moves with
   * every angle and every aspect. What has to fit is the room's field, and the
   * tops of the tallest pieces on the back ranks, so a king there is never cut
   * off and the frame does not breathe as the pieces move.
   */
  private fit(): { distance: number; shift: { x: number; y: number } } {
    const game = this.playable;
    const { half, top, bottom } = this.room!.bounds;
    const pieces = this.bronze && this.turned === this.bronze ? PARLOUR_HEIGHT : this.room!.bounds.pieces;
    const corners: [number, number, number][] = [];
    for (const x of [-1, 1]) {
      for (const z of [-1, 1]) {
        // A back-rank corner piece's top: the square's centre and a king's foot out from it.
        if (game) {
          // LiveBoard frames the four plinth corners on the playing plane.
          corners.push([x * 4.55, 0, z * 4.55]);
          continue;
        }
        corners.push([x * half, top, z * half], [x * half, bottom, z * half], [x * 3.9, pieces, z * 3.9]);
      }
    }
    const halfVertical = Math.tan((this.camera.fov * Math.PI) / 360);
    const halfHorizontal = halfVertical * this.camera.aspect;
    const point = new Vector3();
    const extent = (distance: number) => {
      this.place(distance);
      const view = this.camera.matrixWorldInverse;
      let left = Infinity, right = -Infinity, low = Infinity, high = -Infinity;
      for (const [x, y, z] of corners) {
        point.set(x, y, z).applyMatrix4(view);
        const depth = -point.z;
        if (depth < 0.01) return null;
        const u = point.x / (depth * halfHorizontal);
        const v = point.y / (depth * halfVertical);
        left = Math.min(left, u); right = Math.max(right, u);
        low = Math.min(low, v); high = Math.max(high, v);
      }
      return { left, right, low, high };
    };
    const oblique = this.camera.aspect > 1.15 ? 0.96 : 1.12;
    const overhead = Math.min(1, Math.max(0, (this.elevation - 0.9) / (Math.PI / 2 - 0.9)));
    const allowed = game ? oblique + (0.98 - oblique) * overhead : Board3D.allowed;
    let tooClose = game ? 7.5 : 6;
    let farEnough = game ? 32 : 40;
    for (let i = 0; i < 24; i++) {
      const middle = (tooClose + farEnough) / 2;
      const e = extent(middle);
      const reach = !e ? Infinity : game
        ? Math.max(-e.left, e.right, -e.low, e.high)
        : Math.max(e.right - e.left, e.high - e.low) / 2;
      if (reach > allowed) tooClose = middle;
      else farEnough = middle;
    }
    if (game) return { distance: farEnough, shift: { x: 0, y: 0 } };
    const e = extent(farEnough)!;
    return { distance: farEnough, shift: { x: (e.left + e.right) / 2, y: (e.low + e.high) / 2 } };
  }

  /** LiveBoard's aim: the middle of the board, a little above the squares. */
  private static readonly target = new Vector3(0, 0.2, 0);
  /** How far across the frame the board may reach, where 1 is the edge. */
  private static readonly allowed = 0.95;
  /**
   * The app's exposure against the site's renderer. SceneKit's filmic curve
   * and the ACES one here do not agree about the middle, and at 1 the same
   * lights leave every square a third darker than the app's; this is the
   * stop and a half that puts the squares and the boxwood where the app has
   * them, measured against the app's own renders.
   */
  private static readonly exposure = 1.5;

  private piece(): Mesh {
    const mesh = new Mesh(this.banded.geometries.pawn, this.banded.light);
    mesh.castShadow = true;
    mesh.receiveShadow = true;
    mesh.visible = false;
    this.scene.add(mesh);
    return mesh;
  }

  /**
   * The black room the app opens on, as LiveBoard lights it: Stage with
   * `playable` on — the title's board, plinth and lights, turned down from a
   * shot to a board somebody has to read.
   */
  private buildTheatre(): Room {
    const group = new Group();

    // The squares: the title board's two woods under its drawn grain. The
    // app's field is 0.02 thick and stands 0.004 proud of the plinth it is set
    // into; lifted so its top is at y = 0.
    // Match the two stained woods after the WebGL filmic tone curve.
    const stain = this.playable ? { light: '#cbb896', dark: '#494238' } : undefined;
    const { map, roughness } = boardTexture(1024, stain);
    const top = new BoxGeometry(8, 0.02, 8);
    const surface = new MeshPhysicalMaterial({
      map,
      roughnessMap: roughness,
      // The map is the roughness, as SceneKit reads it; three.js multiplies
      // the two, and anything under one here is a glossier board than the app's.
      roughness: 1,
      // The playing board's varnish, not the title's: low and rough, so the
      // key light is a sheen and not a white pool an ivory piece vanishes in.
      clearcoat: 0.1,
      clearcoatRoughness: 0.68,
    });
    const field = new Mesh(top, surface);
    field.position.y = -0.01;
    field.receiveShadow = true;

    // The ebony plinth and the dark floor it stands on.
    const plinthGeometry = new RoundedBoxGeometry(9.1, 0.25, 9.1, 2, 0.02);
    const plinthMaterial = new MeshPhysicalMaterial({
      color: this.playable ? 0x191a1d : 0x0e1017,
      roughness: 0.34,
      metalness: 0.12,
      clearcoat: 0.7,
      clearcoatRoughness: 0.25,
    });
    const plinth = new Mesh(plinthGeometry, plinthMaterial);
    plinth.position.y = -0.017 - 0.125;
    plinth.receiveShadow = true;
    const floorGeometry = new PlaneGeometry(200, 200);
    const floorMaterial = new MeshStandardMaterial({ color: 0x02030a, roughness: 0.95 });
    const floor = new Mesh(floorGeometry, floorMaterial);
    floor.rotation.x = -Math.PI / 2;
    floor.position.y = -0.256;
    floor.receiveShadow = true;

    // The files and ranks on the plinth: BoardSurface.coordinates, unlit, so
    // they read as well in the corner the key does not reach as under it.
    const ink = new CanvasTexture(letters(1024, 'rgba(235, 224, 199, 0.62)') as HTMLCanvasElement);
    ink.colorSpace = SRGBColorSpace;
    ink.anisotropy = Math.min(8, this.renderer.capabilities.getMaxAnisotropy());
    const paintGeometry = new PlaneGeometry(9.1, 9.1);
    const paint = new MeshBasicMaterial({ map: ink, transparent: true, depthWrite: false });
    const coordinates = new Mesh(paintGeometry, paint);
    coordinates.rotation.x = -Math.PI / 2;
    coordinates.position.y = -0.0155;

    if (this.playable) {
      // SceneKit's deferred shadows also shade the light reflected from the room.
      // Keep that shadow over the inlays and the plinth as the board turns.
      const shadowMaterial = new ShadowMaterial({ opacity: 0.32, depthWrite: false });
      const shadowPlane = new PlaneGeometry(9.1, 9.1);
      const shadow = new Mesh(shadowPlane, shadowMaterial);
      shadow.rotation.x = -Math.PI / 2;
      shadow.position.y = 0.011;
      shadow.receiveShadow = true;
      shadow.renderOrder = 12;
      group.add(shadow);
      this.disposables.push(shadowPlane, shadowMaterial);
    }

    group.add(field, plinth, floor, coordinates);
    this.disposables.push(
      top, surface, map, roughness, plinthGeometry, plinthMaterial, floorGeometry, floorMaterial,
      ink, paintGeometry, paint,
    );

    const environment = this.gradientEnvironment();
    return {
      group,
      lights: this.theatreLights(),
      environment,
      environmentIntensity: this.playable ? 0.34 : 0.1,
      fog: this.playable ? new Fog(0x05060a, 16, 44) : null,
      background: this.playable ? new Color(0x05060a) : null,
      coordinates,
      bounds: { half: 4.55, top: -0.017, bottom: -0.267, pieces: 1.44 },
    };
  }

  /** TitleSequence.buildEnvironment: a gradient for the brass and the lacquer to reflect. */
  private gradientEnvironment(): Texture {
    // PMREM derives its cube-map face size from one quarter of the input width.
    // The playable board needs the full reflection map for the ebony and brass.
    const width = this.playable ? 512 : 8;
    const height = this.playable ? 256 : 32;
    const strip = scratch(width, height);
    const ctx = strip.getContext('2d') as Canvas2D;
    const sky = ctx.createLinearGradient(0, 0, 0, height);
    sky.addColorStop(0, '#fff6e6');
    sky.addColorStop(0.35, '#c8c2b4');
    sky.addColorStop(0.52, '#5c6070');
    sky.addColorStop(0.7, '#22262f');
    sky.addColorStop(1, '#0a0b10');
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, width, height);
    const equirect = new CanvasTexture(strip as HTMLCanvasElement);
    equirect.mapping = EquirectangularReflectionMapping;
    equirect.colorSpace = SRGBColorSpace;
    const pmrem = new PMREMGenerator(this.renderer);
    const target = pmrem.fromEquirectangular(equirect);
    equirect.dispose();
    pmrem.dispose();
    this.disposables.push(target);
    return target.texture;
  }

  /**
   * Stage.buildLights with `playable` on: the warm key behind the far side,
   * wide and soft and aimed at the middle, the cold rim, the fill and a lifted
   * ambient — the room turned down from a title shot to a board being read.
   */
  private theatreLights(): Object3D[] {
    // SceneKit's cone is 34°/78° across; three.js takes half the outer angle
    // and the soft part as a fraction of it.
    const key = new SpotLight(this.playable ? 0xffbd76 : 0xffcf94, this.playable ? 390 : 290, 36, (39 * Math.PI) / 180, 1 - 17 / 39, 2);
    key.position.set(6.5, 8.5, -5.0);
    key.target.position.set(0, 0, -0.3);
    key.castShadow = true;
    key.shadow.mapSize.set(2048, 2048);
    if (this.playable) {
      key.shadow.radius = 4;
      key.shadow.intensity = 0.95;
    }
    key.shadow.bias = -0.0012;
    key.shadow.normalBias = 0.022;
    key.shadow.camera.near = 1;
    key.shadow.camera.far = 30;
    // The app's rim colour, not the title's bluer one: the shadows on the
    // squares take it, and 0x5d84c6 left them cold where the app's are grey.
    const rim = new SpotLight(0x7c93b8, 123, 36, (39 * Math.PI) / 180, 1 - 15 / 39, 2);
    rim.position.set(-8.5, 3.2, -6.0);
    rim.target.position.set(0, 0.3, 0);
    const fill = new DirectionalLight(0x8ea6cc, this.playable ? 0.32 : 0.65);
    fill.position.set(-3, 6, 8);
    this.disposables.push({ dispose: () => key.shadow.dispose() });
    return [key, key.target, rim, rim.target, fill, new AmbientLight(0x2a3246, 1.6)];
  }

  /** Drag to walk round the board, as the app's round board turns under a finger. */
  private dragToTurn(): void {
    let last: { x: number; y: number } | null = null;
    this.canvas.style.touchAction = this.canMoveFrom ? 'none' : 'pan-y';
    this.canvas.addEventListener('pointerdown', (event) => {
      if (this.canMoveFrom) {
        const square = this.squareAt(event.offsetX, event.offsetY);
        if (square && this.canMoveFrom(square)) { last = null; return; }
      }
      last = { x: event.clientX, y: event.clientY };
      this.canvas.setPointerCapture(event.pointerId);
    });
    this.canvas.addEventListener('pointermove', (event) => {
      if (!last) return;
      const game = this.playable;
      const scale = game ? Math.PI * 1.4 / Math.max(1, this.size.width) : 0.008;
      this.azimuth -= (event.clientX - last.x) * scale;
      const elevation = this.elevation + (event.clientY - last.y) * (game ? scale * 0.7 : 0.005);
      this.elevation = Math.min(game ? Math.PI / 2 : 1.45, Math.max(game ? 0.06 : 0.45, elevation));
      last = { x: event.clientX, y: event.clientY };
      this.render();
    });
    const end = () => (last = null);
    this.canvas.addEventListener('pointerup', end);
    this.canvas.addEventListener('pointercancel', end);
  }
}
