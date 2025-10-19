import React from 'react';
import { useGLTF } from '@react-three/drei/native';

export default function Model(props: JSX.IntrinsicElements['group']) {
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  const { scene } = useGLTF(require('../assets/chess_board.glb'));

  return (
    <primitive 
      object={scene} 
      {...props} 
      scale={0.5} 
      position={[0, 0, 0]} 
    />
  );
}