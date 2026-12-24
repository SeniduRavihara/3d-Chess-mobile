import { invalidate, useFrame, useThree } from '@react-three/fiber/native';
import React, { useEffect, useMemo, useState } from 'react';
import { GestureResponderEvent, LayoutChangeEvent } from 'react-native';
import {
  Matrix4,
  OrthographicCamera,
  PerspectiveCamera,
  Quaternion,
  Spherical,
  Vector2,
  Vector3,
} from 'three';

const EPSILON = 0.000001;
const ZOOM_SPEED_THRESHOLD = 0.5;
const ROTATION_THRESHOLD = 0.01;

export enum ControlsMode {
  ORBIT = 'orbit',
  MAP = 'map',
}

const partialScope = {
  camera: undefined as PerspectiveCamera | OrthographicCamera | undefined,
  enabled: true,
  target: undefined as unknown as Vector3,
  minZoom: 0,
  maxZoom: Infinity,
  minPolarAngle: 0,
  maxPolarAngle: Math.PI,
  minAzimuthAngle: -Infinity,
  maxAzimuthAngle: Infinity,
  dampingFactor: 0.05,
  enableZoom: true,
  zoomSpeed: 1.0,
  enableRotate: true,
  rotateSpeed: 1.0,
  enablePan: true,
  panSpeed: 1.0,
  ignoreQuickPress: false,
};

function getShortestAngle(from: number, to: number): number {
  const diff = ((to - from + Math.PI) % (2 * Math.PI)) - Math.PI;
  return diff < -Math.PI ? diff + 2 * Math.PI : diff;
}

const STATE = {
  NONE: 0,
  PAN: 1,
  ROTATE: 2,
  DOLLY: 3,
  ROTATE_OR_ZOOM: 4,
} as const;

export function useCreateControls(mode: ControlsMode) {
  const [height, setHeight] = useState(0);

  const [scope] = useState(() => ({
    ...partialScope,
    mode,
    target: new Vector3(),
    onChange: (_event: { target: typeof partialScope }) => {},
  }));

  const internals = useMemo(
    () => ({
      moveStart: new Vector3(),
      rotateStart: new Vector2(),
      rotateEnd: new Vector2(),
      rotateDelta: new Vector2(),
      dollyStart: 0,
      dollyEnd: 0,
      panStart: new Vector2(),
      panEnd: new Vector2(),
      panDelta: new Vector2(),
      panOffset: new Vector3(),
      spherical: new Spherical(),
      sphericalDelta: new Spherical(),
      scale: 1,
      state: STATE.NONE as number,
      initialDistance: 0,
      initialRotation: 0,
      lastMoveTimestamp: 0,
    }),
    [],
  );

  const functions = useMemo(() => {
    return {
      shouldClaimTouch(event: GestureResponderEvent) {
        if (!scope.ignoreQuickPress) return true;

        if (event.nativeEvent.touches.length === 1) {
          const {
            pageX: x,
            pageY: y,
            timestamp: t,
          } = event.nativeEvent.touches[0];

          const dx = Math.abs(internals.moveStart.x - x);
          const dy = Math.abs(internals.moveStart.y - y);
          const dt = Math.pow(internals.moveStart.z - t, 2);

          if (
            !internals.moveStart.length() ||
            (dx * dt <= 1000 && dy * dt <= 1000)
          ) {
            internals.moveStart.set(x, y, t);
            return false;
          }

          internals.moveStart.set(0, 0, 0);
        }

        return true;
      },

      handleTouchStartRotate(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length === 1) {
          internals.rotateStart.set(
            event.nativeEvent.touches[0].pageX,
            event.nativeEvent.touches[0].pageY,
          );
        } else if (event.nativeEvent.touches.length === 2) {
          const x =
            0.5 *
            (event.nativeEvent.touches[0].pageX +
              event.nativeEvent.touches[1].pageX);
          const y =
            0.5 *
            (event.nativeEvent.touches[0].pageY +
              event.nativeEvent.touches[1].pageY);

          internals.rotateStart.set(x, y);
        }
      },

      handleTouchStartDolly(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length === 2) {
          const dx =
            event.nativeEvent.touches[0].pageX -
            event.nativeEvent.touches[1].pageX;
          const dy =
            event.nativeEvent.touches[0].pageY -
            event.nativeEvent.touches[1].pageY;
          const distance = Math.sqrt(dx * dx + dy * dy);

          internals.dollyStart = distance;
        }
      },

      handleTouchStartPan(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length === 1) {
          internals.panStart.set(
            event.nativeEvent.touches[0].pageX,
            event.nativeEvent.touches[0].pageY,
          );
        } else if (event.nativeEvent.touches.length === 2) {
          const x =
            0.5 *
            (event.nativeEvent.touches[0].pageX +
              event.nativeEvent.touches[1].pageX);
          const y =
            0.5 *
            (event.nativeEvent.touches[0].pageY +
              event.nativeEvent.touches[1].pageY);

          internals.panStart.set(x, y);
        }
      },

      handleTouchStartDollyPan(event: GestureResponderEvent) {
        if (scope.enableZoom) this.handleTouchStartDolly(event);
        if (scope.enablePan) this.handleTouchStartPan(event);
      },

      onTouchStart(event: GestureResponderEvent) {
        if (!scope.enabled) return;

        if (scope.mode === ControlsMode.MAP) {
          switch (event.nativeEvent.touches.length) {
            case 1:
              if (!scope.enablePan) return;
              this.handleTouchStartPan(event);
              internals.state = STATE.PAN;
              break;
            case 2:
              this.handleTouchStartRotateOrZoom(event);
              internals.state = STATE.ROTATE_OR_ZOOM;
              break;
            default:
              internals.state = STATE.NONE;
          }
        } else {
          switch (event.nativeEvent.touches.length) {
            case 1:
              if (!scope.enableRotate) return;
              this.handleTouchStartRotate(event);
              internals.state = STATE.ROTATE;
              break;
            case 2:
              if (scope.enableZoom) this.handleTouchStartDolly(event);
              if (scope.enablePan) this.handleTouchStartPan(event);
              internals.state = STATE.DOLLY;
              break;
            default:
              internals.state = STATE.NONE;
          }
        }
      },

      rotateLeft(angle: number) {
        internals.sphericalDelta.theta -= angle;
      },

      rotateUp(angle: number) {
        internals.sphericalDelta.phi -= angle;
      },

      handleTouchMoveRotate(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length === 1) {
          internals.rotateEnd.set(
            event.nativeEvent.pageX,
            event.nativeEvent.pageY,
          );
        } else if (event.nativeEvent.touches.length === 2) {
          const x =
            0.5 *
            (event.nativeEvent.touches[0].pageX +
              event.nativeEvent.touches[1].pageX);
          const y =
            0.5 *
            (event.nativeEvent.touches[0].pageY +
              event.nativeEvent.touches[1].pageY);
          internals.rotateEnd.set(x, y);
        }

        internals.rotateDelta
          .subVectors(internals.rotateEnd, internals.rotateStart)
          .multiplyScalar(scope.rotateSpeed);

        if (height) {
          this.rotateLeft((2 * Math.PI * internals.rotateDelta.x) / height);
          this.rotateUp((2 * Math.PI * internals.rotateDelta.y) / height);
        }

        internals.rotateStart.copy(internals.rotateEnd);
      },

      dollyOut(dollyScale: number) {
        internals.scale /= dollyScale;
      },

      handleTouchMoveDolly(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length === 2) {
          const dx =
            event.nativeEvent.touches[0].pageX -
            event.nativeEvent.touches[1].pageX;
          const dy =
            event.nativeEvent.touches[0].pageY -
            event.nativeEvent.touches[1].pageY;
          const distance = Math.sqrt(dx * dx + dy * dy);

          internals.dollyEnd = distance;
          this.dollyOut(
            Math.pow(internals.dollyEnd / internals.dollyStart, scope.zoomSpeed),
          );
          internals.dollyStart = internals.dollyEnd;
        }
      },

      panLeft(distance: number, objectMatrix: Matrix4) {
        const v = new Vector3();
        v.setFromMatrixColumn(objectMatrix, 0);
        v.multiplyScalar(-distance);
        internals.panOffset.add(v);
      },

      panUp(distance: number, objectMatrix: Matrix4) {
        const v = new Vector3();
        v.setFromMatrixColumn(objectMatrix, 1);
        v.multiplyScalar(distance);
        internals.panOffset.add(v);
      },

      pan(deltaX: number, deltaY: number) {
        if (!scope.camera) return;

        const position = scope.camera.position;
        let targetDistance = position.clone().sub(scope.target).length();

        const linearSquare = (x: number) =>
          x + (1 - Math.exp(-x / 10000)) * (x * x - x + 1 / 4);

        const distanceScale = (scope.camera as PerspectiveCamera).isPerspectiveCamera
          ? (scope.camera as PerspectiveCamera).fov / 2
          : (1 / linearSquare(scope.camera.zoom)) * scope.zoomSpeed * 300;

        targetDistance *= Math.tan((distanceScale * Math.PI) / 180.0);

        if (height) {
          this.panLeft((2 * deltaX * targetDistance) / height, scope.camera.matrix);
          this.panUp((2 * deltaY * targetDistance) / height, scope.camera.matrix);
        }
      },

      handleTouchMovePan(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length === 1) {
          internals.panEnd.set(event.nativeEvent.pageX, event.nativeEvent.pageY);
        } else if (event.nativeEvent.touches.length === 2) {
          const x =
            0.5 *
            (event.nativeEvent.touches[0].pageX +
              event.nativeEvent.touches[1].pageX);
          const y =
            0.5 *
            (event.nativeEvent.touches[0].pageY +
              event.nativeEvent.touches[1].pageY);
          internals.panEnd.set(x, y);
        } else {
          return;
        }

        internals.panDelta
          .subVectors(internals.panEnd, internals.panStart)
          .multiplyScalar(scope.panSpeed);
        this.pan(internals.panDelta.x, internals.panDelta.y);
        internals.panStart.copy(internals.panEnd);
      },

      handleTouchMoveDollyPan(event: GestureResponderEvent) {
        if (scope.enableZoom) this.handleTouchMoveDolly(event);
        if (scope.enablePan) this.handleTouchMovePan(event);
      },

      onTouchMove(event: GestureResponderEvent) {
        if (!scope.enabled) return;

        switch (internals.state) {
          case STATE.ROTATE:
            if (scope.mode !== ControlsMode.ORBIT) return;
            if (!scope.enableRotate) return;
            this.handleTouchMoveRotate(event);
            update();
            break;

          case STATE.DOLLY:
            if (scope.mode !== ControlsMode.ORBIT) return;
            if (!scope.enableZoom && !scope.enablePan) return;
            this.handleTouchMoveDollyPan(event);
            update();
            break;

          case STATE.PAN:
            if (scope.mode !== ControlsMode.MAP) return;
            if (!scope.enablePan) return;
            this.handleTouchMovePan(event);
            update();
            break;

          case STATE.ROTATE_OR_ZOOM:
            if (scope.mode !== ControlsMode.MAP) return;
            this.handleTouchMoveRotateOrZoom(event);
            update();
            break;

          default:
            internals.state = STATE.NONE;
        }
      },

      handleTouchStartRotateOrZoom(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length !== 2) return;

        const touch1 = event.nativeEvent.touches[0];
        const touch2 = event.nativeEvent.touches[1];

        const dx = touch2.pageX - touch1.pageX;
        const dy = touch2.pageY - touch1.pageY;
        const distance = Math.sqrt(dx * dx + dy * dy);

        internals.initialDistance = distance;
        internals.initialRotation = Math.atan2(dy, dx);
        internals.lastMoveTimestamp = event.nativeEvent.timestamp;

        const midX = (touch1.pageX + touch2.pageX) / 2;
        const midY = (touch1.pageY + touch2.pageY) / 2;
        internals.rotateStart.set(midX, midY);
      },

      handleTouchMoveRotateOrZoom(event: GestureResponderEvent) {
        if (event.nativeEvent.touches.length !== 2) return;

        const touch1 = event.nativeEvent.touches[0];
        const touch2 = event.nativeEvent.touches[1];

        const dx = touch2.pageX - touch1.pageX;
        const dy = touch2.pageY - touch1.pageY;
        const distance = Math.sqrt(dx * dx + dy * dy);

        const currentAngle = Math.atan2(dy, dx);
        const angleDelta = getShortestAngle(internals.initialRotation, currentAngle);

        const midX = (touch1.pageX + touch2.pageX) / 2;
        const midY = (touch1.pageY + touch2.pageY) / 2;
        const deltaY = midY - internals.rotateStart.y;

        const timeDelta =
          event.nativeEvent.timestamp - internals.lastMoveTimestamp;
        const distanceDelta = Math.abs(distance - internals.initialDistance);
        const zoomSpeed = distanceDelta / timeDelta;

        if (zoomSpeed > ZOOM_SPEED_THRESHOLD && scope.enableZoom) {
          const scale = distance / internals.initialDistance;
          this.dollyOut(Math.pow(scale, scope.zoomSpeed));
        }

        if (Math.abs(angleDelta) > ROTATION_THRESHOLD) {
          this.rotateLeft(-angleDelta * scope.rotateSpeed);
        }

        if (Math.abs(deltaY) > 2) {
          const tiltSpeed = 0.01 * scope.rotateSpeed;
          this.rotateUp(deltaY * tiltSpeed);
        }

        internals.rotateStart.set(midX, midY);
        internals.initialDistance = distance;
        internals.initialRotation = currentAngle;
        internals.lastMoveTimestamp = event.nativeEvent.timestamp;
      },
    };
  }, [height, scope, internals]);

  const update = useMemo(() => {
    const offset = new Vector3();
    const lastPosition = new Vector3();
    const lastQuaternion = new Quaternion();
    const twoPI = 2 * Math.PI;

    return () => {
      if (!scope.camera) return;

      const position = scope.camera.position;
      const quat = new Quaternion().setFromUnitVectors(
        scope.camera.up,
        new Vector3(0, 1, 0),
      );
      const quatInverse = quat.clone().invert();

      offset.copy(position).sub(scope.target);
      offset.applyQuaternion(quat);

      internals.spherical.setFromVector3(offset);

      internals.spherical.theta +=
        internals.sphericalDelta.theta * scope.dampingFactor;
      internals.spherical.phi +=
        internals.sphericalDelta.phi * scope.dampingFactor;

      const min = scope.minAzimuthAngle;
      const max = scope.maxAzimuthAngle;

      if (isFinite(min) && isFinite(max)) {
        let adjMin = min;
        let adjMax = max;
        if (adjMin < -Math.PI) adjMin += twoPI;
        else if (adjMin > Math.PI) adjMin -= twoPI;

        if (adjMax < -Math.PI) adjMax += twoPI;
        else if (adjMax > Math.PI) adjMax -= twoPI;

        if (adjMin <= adjMax) {
          internals.spherical.theta = Math.max(
            adjMin,
            Math.min(adjMax, internals.spherical.theta),
          );
        } else {
          internals.spherical.theta =
            internals.spherical.theta > (adjMin + adjMax) / 2
              ? Math.max(adjMin, internals.spherical.theta)
              : Math.min(adjMax, internals.spherical.theta);
        }
      }

      internals.spherical.phi = Math.max(
        scope.minPolarAngle + EPSILON,
        Math.min(scope.maxPolarAngle - EPSILON, internals.spherical.phi),
      );

      if ((scope.camera as PerspectiveCamera).isPerspectiveCamera) {
        internals.spherical.radius *= internals.scale;
      } else {
        scope.camera.zoom = Math.max(
          Math.min(
            scope.camera.zoom / (internals.scale * scope.zoomSpeed),
            scope.maxZoom,
          ),
          scope.minZoom,
        );
        scope.camera.updateProjectionMatrix();
      }

      internals.spherical.radius = Math.max(
        scope.minZoom,
        Math.min(scope.maxZoom, internals.spherical.radius),
      );

      scope.target.addScaledVector(internals.panOffset, scope.dampingFactor);

      offset.setFromSpherical(internals.spherical);
      offset.applyQuaternion(quatInverse);

      position.copy(scope.target).add(offset);
      scope.camera.lookAt(scope.target);

      internals.sphericalDelta.theta *= 1 - scope.dampingFactor;
      internals.sphericalDelta.phi *= 1 - scope.dampingFactor;
      internals.panOffset.multiplyScalar(1 - scope.dampingFactor);
      internals.scale = 1;

      if (
        lastPosition.distanceToSquared(scope.camera.position) > EPSILON ||
        8 * (1 - lastQuaternion.dot(scope.camera.quaternion)) > EPSILON
      ) {
        invalidate();
        scope.onChange({ target: scope });
        lastPosition.copy(scope.camera.position);
        lastQuaternion.copy(scope.camera.quaternion);
      }
    };
  }, [internals, scope]);

  const events = useMemo(
    () => ({
      onLayout(event: LayoutChangeEvent) {
        setHeight(event.nativeEvent.layout.height);
      },

      onStartShouldSetResponder(event: GestureResponderEvent) {
        if (!scope.enabled || !functions.shouldClaimTouch(event)) return false;
        functions.onTouchStart(event);
        return true;
      },

      onMoveShouldSetResponder(event: GestureResponderEvent) {
        if (!scope.enabled || !functions.shouldClaimTouch(event)) return false;
        functions.onTouchStart(event);
        return true;
      },

      onResponderMove(event: GestureResponderEvent) {
        if (internals.state !== event.nativeEvent.touches.length) {
          functions.onTouchStart(event);
        }
        functions.onTouchMove(event);
      },

      onResponderRelease() {
        internals.state = STATE.NONE;
      },
    }),
    [functions, internals, scope],
  );

  return {
    scope,
    functions: {
      ...functions,
      update,
    },
    events,
  };
}

export type ControlsProps = Partial<
  Omit<ReturnType<typeof useCreateControls>['scope'], 'camera'>
>;

type ControlsInternalProps = ControlsProps & {
  controls: ReturnType<typeof useCreateControls>;
};

function Controls({ controls, ...props }: ControlsInternalProps) {
  const camera = useThree((state) => state.camera);

  useEffect(() => {
    if (
      (camera as PerspectiveCamera).isPerspectiveCamera ||
      (camera as OrthographicCamera).isOrthographicCamera
    ) {
      controls.scope.camera = camera as PerspectiveCamera | OrthographicCamera;
    } else {
      throw new Error(
        'The camera must be a PerspectiveCamera or OrthographicCamera for controls to work',
      );
    }
  }, [camera, controls.scope]);

  useEffect(() => {
    for (const prop in props) {
      (controls.scope[prop as keyof typeof controls.scope] as any) =
        props[prop as keyof typeof props];
    }
  }, [props, controls.scope]);

  useFrame(controls.functions.update, -1);

  return null;
}

export default function useControls(mode = ControlsMode.ORBIT) {
  // Call useCreateControls at the top level of the hook, conforming to React 19 rules of hooks
  const controls = useCreateControls(mode);

  const ControlsComponent = useMemo(
    () => (props: ControlsProps) => <Controls controls={controls} {...props} />,
    [controls],
  );

  return [ControlsComponent, controls.events] as const;
}
