import React, { useMemo, useRef } from 'react';
import { useGLTF } from '@react-three/drei/native';
import { useFrame } from '@react-three/fiber/native';
import type { Group, MeshStandardMaterial } from 'three';
import { MODEL_OFFSET, MODEL_SCALE, PITCH_X, PITCH_Z, splitModel, squareX, squareZ, Template } from './boardGeometry';
import type { Board, Move } from './chess';

type Square = [number, number];
type Props = { board: Board; last: Move | null; selected: Square | null; targets: Move[]; check: Square | null };

function Piece({ template, square, from }: { template: Template; square: Square; from: Square | null }) {
  const group = useRef<Group>(null), progress = useRef(from ? 0 : 1);
  const start = from ?? square;
  useFrame((_, delta) => {
    if (!group.current || progress.current >= 1) return;
    progress.current = Math.min(1, progress.current + delta / 0.3);
    const t = progress.current * progress.current * (3 - 2 * progress.current);
    group.current.position.set(
      squareX(start[0]) + (squareX(square[0]) - squareX(start[0])) * t,
      Math.sin(t * Math.PI) * 0.6,
      squareZ(start[1]) + (squareZ(square[1]) - squareZ(start[1])) * t,
    );
  });
  return <group ref={group} position={[squareX(start[0]), 0, squareZ(start[1])]}>
    <mesh geometry={template.geometry} material={template.material} />
  </group>;
}

function Highlight({ square, color, opacity, shape = 'fill' }: { square: Square; color: string; opacity: number; shape?: 'fill' | 'dot' | 'ring' }) {
  return <mesh position={[squareX(square[0]), shape === 'fill' ? 0.012 : 0.02, squareZ(square[1])]} rotation={[-Math.PI / 2, 0, 0]}>
    {shape === 'fill' ? <planeGeometry args={[PITCH_X, PITCH_Z]} /> : shape === 'dot' ? <circleGeometry args={[0.15, 24]} /> : <ringGeometry args={[0.38, 0.46, 32]} />}
    <meshBasicMaterial color={color} transparent opacity={opacity} depthWrite={false} />
  </mesh>;
}

/** Where the piece now on this square came from in the last move, including the rook when castling. */
function origin(last: Move | null, r: number, c: number): Square | null {
  if (!last) return null;
  if (last.to[0] === r && last.to[1] === c) return last.from;
  if (last.castle && r === last.to[0] && c === (last.castle === 'K' ? 5 : 3)) return [r, last.castle === 'K' ? 7 : 0];
  return null;
}

export default function Model({ board, last, selected, targets, check }: Props) {
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  const gltf = useGLTF(require('../assets/chess_board.glb')) as any;
  const model = useMemo(() => {
    const split = splitModel(gltf.scene);
    // Highly metallic pieces look almost black without an environment map.
    for (const key in split.templates) {
      const material = split.templates[key].material.clone() as MeshStandardMaterial;
      material.metalness = 0.15;
      split.templates[key].material = material;
    }
    return split;
  }, [gltf.scene]);
  // Only animate a move that happens while the board is on screen, not the one shown when it opens or after undo.
  const seen = useRef(last), steps = useRef(0), animated = useRef<Move | null>(null);
  if (seen.current !== last) { seen.current = last; steps.current++; animated.current = last; }
  const destinations = targets.filter((m, i) => targets.findIndex(o => o.to[0] === m.to[0] && o.to[1] === m.to[1]) === i);

  return <group>
    <group position={MODEL_OFFSET}><primitive object={model.board} scale={MODEL_SCALE} /></group>
    {last && <><Highlight square={last.from} color="#e6bf4d" opacity={0.35} /><Highlight square={last.to} color="#e6bf4d" opacity={0.45} /></>}
    {selected && <Highlight square={selected} color="#59cc66" opacity={0.6} />}
    {check && <Highlight square={check} color="#f23326" opacity={0.6} />}
    {destinations.map(m => <Highlight key={m.to.join()} square={m.to} color="#59cc66" opacity={0.95} shape={board[m.to[0]][m.to[1]] || m.enPassant ? 'ring' : 'dot'} />)}
    {board.flatMap((line, r) => line.map((piece, c) => {
      if (!piece) return null;
      const from = origin(animated.current, r, c);
      return <Piece key={`${r}-${c}-${piece.side}${piece.kind}-${from ? steps.current : 0}`} template={model.templates[piece.side + piece.kind]} square={[r, c]} from={from} />;
    }))}
  </group>;
}
