import { Box3, BufferGeometry, Camera, Material, Mesh, Object3D, Plane, Raycaster, Vector2, Vector3 } from 'three';
import type { Board, Kind, Side } from './chess';

// Measured from assets/chess_board.glb. One board unit is about one square; White sits at -X, the a-file at -Z.
const ROOT_SCALE = 0.002925048815, UNIT = 71.35;
export const MODEL_SCALE = 1 / (ROOT_SCALE * UNIT);
export const MODEL_OFFSET: [number, number, number] = [-1.4 / UNIT, -57.5 / UNIT, -11 / UNIT];
export const PITCH_X = 70.73 / UNIT, PITCH_Z = 71.97 / UNIT;
export const squareX = (row: number) => (3.5 - row) * PITCH_X;
export const squareZ = (col: number) => (col - 3.5) * PITCH_Z;

export type Template = { geometry: BufferGeometry; material: Material };
const KINDS: Record<string, Kind> = { Pawn: 'P', Knight: 'N', Bishop: 'B', Rook: 'R', Queen: 'Q', King: 'K' };
const HEIGHT: Record<Kind, number> = { P: 1.11, N: 1.39, B: 1.57, R: 1.28, Q: 1.8, K: 2.09 };

/** Splits the model into the bare board and one centred template per piece type. The original scene is left alone. */
export function splitModel(source: Object3D) {
  const board = source.clone(true);
  board.updateMatrixWorld(true);
  const templates: Record<string, Template> = {};
  const remove: Object3D[] = [];
  board.traverse(node => {
    const match = /^([WB])_(Pawn|Knight|Bishop|Rook|Queen|King)(_\d)?$/.exec(node.name);
    if (!match) return;
    remove.push(node);
    const key = match[1].toLowerCase() + KINDS[match[2]];
    node.traverse(child => {
      const mesh = child as Mesh;
      if (!mesh.isMesh || templates[key]) return;
      const geometry = mesh.geometry.clone().applyMatrix4(mesh.matrixWorld).scale(MODEL_SCALE, MODEL_SCALE, MODEL_SCALE);
      const box = new Box3().setFromBufferAttribute(geometry.attributes.position as any);
      geometry.translate(-(box.min.x + box.max.x) / 2, -box.min.y, -(box.min.z + box.max.z) / 2);
      templates[key] = { geometry, material: mesh.material as Material };
    });
  });
  remove.forEach(node => node.removeFromParent());
  return { board, templates };
}

/** Squares under a tap, best guess first: the piece that was touched, then the square behind it. x and y run -1..1, y up. */
export function pickSquares(x: number, y: number, camera: Camera, board: Board): [number, number][] {
  const caster = new Raycaster();
  caster.setFromCamera(new Vector2(x, y), camera);
  const { origin, direction } = caster.ray, result: [number, number][] = [], centre = new Vector3();
  let nearest = Infinity, hit: [number, number] | null = null;
  board.forEach((line, r) => line.forEach((piece, c) => {
    if (!piece) return;
    for (let i = 0; i <= 6; i++) {
      centre.set(squareX(r), (HEIGHT[piece.kind] * i) / 6, squareZ(c));
      const t = centre.clone().sub(origin).dot(direction), radius = i === 0 ? 0.32 : 0.22;
      if (t < nearest && caster.ray.distanceSqToPoint(centre) < radius * radius) { nearest = t; hit = [r, c]; }
    }
  }));
  if (hit) result.push(hit);
  const ground = caster.ray.intersectPlane(new Plane(new Vector3(0, 1, 0), 0), new Vector3());
  if (ground) {
    const r = Math.round(3.5 - ground.x / PITCH_X), c = Math.round(3.5 + ground.z / PITCH_Z);
    if (r >= 0 && r < 8 && c >= 0 && c < 8 && !(hit && hit[0] === r && hit[1] === c)) result.push([r, c]);
  }
  return result;
}

/** Camera distance that fits the whole board, also on narrow screens (40 degree vertical field of view). */
export const cameraDistance = (aspect: number) => Math.max(12.5, 5.4 / (Math.tan(Math.PI / 9) * aspect) + 2.5);
export type PieceKey = `${Side}${Kind}`;
