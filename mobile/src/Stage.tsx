import { Canvas, createPicture, matchFont, Picture, Skia, type SkPicture } from '@shopify/react-native-skia';
import * as Haptics from 'expo-haptics';
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  type GestureResponderEvent,
  Platform,
  Pressable,
  StyleSheet,
  useWindowDimensions,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { type Box, Geometry } from './geometry';
import { createPen } from './pen';
import { BAR_PAD, CONNECT, LIVE, type Scene } from './scene';

type Props = {
  scene: Scene;
  mode: number;
  speaker: string;
  readLevel: () => number;
  onTalk: () => void;
  onSpeaker: () => void;
  onHealth: () => void;
  onLevels: () => void;
};

const at = ([l, t, r, b]: Box) =>
  ({ position: 'absolute', left: l, top: t, width: r - l, height: b - t }) as const;

/** Draws the scene every frame and lays invisible controls over it for touch and screen readers. */
export function Stage({ scene, mode, speaker, readLevel, onTalk, onSpeaker, onHealth, onLevels }: Props) {
  const { width, height, fontScale } = useWindowDimensions();
  const inset = useSafeAreaInsets();
  const geo = useMemo(
    () => new Geometry(width, height, inset.left, inset.top, inset.right, inset.bottom),
    [width, height, inset.left, inset.top, inset.right, inset.bottom],
  );
  const brush = useMemo(() => {
    const family = Platform.select({ ios: 'Helvetica Neue', default: 'sans-serif-medium' });
    return createPen(Skia, matchFont({ fontFamily: family, fontSize: 16, fontWeight: '500' }));
  }, []);
  const [picture, setPicture] = useState<SkPicture | null>(null);

  useEffect(() => {
    scene.textScale = Math.min(1.3, fontScale);
  }, [scene, fontScale]);

  useEffect(() => {
    let last = 0;
    let id = requestAnimationFrame(function frame(now) {
      scene.level = readLevel();
      scene.step(last ? (now - last) / 1000 : 0);
      last = now;
      setPicture(createPicture((c) => scene.draw(brush.on(c), geo), { width: geo.w, height: geo.h }));
      id = requestAnimationFrame(frame);
    });
    return () => cancelAnimationFrame(id);
  }, [scene, geo, brush, readLevel]);

  const from = useRef({ x: 0, y: 0 });
  const r = geo.blobR * 1.1;
  const blob: Box = [geo.blobX - r, geo.blobY - r, geo.blobX + r, geo.blobY + r];

  return (
    <View style={styles.fill}>
      <Canvas style={StyleSheet.absoluteFill}>{picture && <Picture picture={picture} />}</Canvas>

      <Pressable
        style={at(geo.chip)}
        accessibilityRole="button"
        accessibilityLabel={mode === CONNECT ? 'No speaker connected' : `Connected to ${speaker}`}
        accessibilityHint="Opens Bluetooth settings"
        onPress={onSpeaker}
        onLongPress={onHealth}
      />

      <View
        style={at(blob)}
        accessible
        accessibilityRole="button"
        accessibilityLabel={
          mode === LIVE ? 'Stop talking' : mode === CONNECT ? 'Connect a Bluetooth speaker' : 'Start talking'
        }
        accessibilityActions={[{ name: 'activate' }]}
        onAccessibilityAction={onTalk}
        onStartShouldSetResponder={() => true}
        onResponderGrant={(e) => {
          from.current = { x: e.nativeEvent.pageX, y: e.nativeEvent.pageY };
          scene.pullX = scene.pullY = 0;
          scene.pressed = true;
        }}
        onResponderMove={(e) => {
          scene.pullX = e.nativeEvent.pageX - from.current.x;
          scene.pullY = e.nativeEvent.pageY - from.current.y;
        }}
        onResponderRelease={() => {
          scene.pressed = false;
          if (Math.hypot(scene.pullX, scene.pullY) < 24) onTalk();
        }}
        onResponderTerminate={() => {
          scene.pressed = false;
        }}
      />

      <Slider box={geo.micBar} index={0} label="Mic level" max={400} scene={scene} onLevels={onLevels} />
      <Slider box={geo.echoBar} index={1} label="Echo guard" max={100} scene={scene} onLevels={onLevels} />
    </View>
  );
}

type SliderProps = {
  box: Box;
  index: 0 | 1;
  label: string;
  max: number;
  scene: Scene;
  onLevels: () => void;
};

function Slider({ box, index, label, max, scene, onLevels }: SliderProps) {
  const key = index === 0 ? 'mic' : 'echo';
  const [value, setValue] = useState(scene[key]);

  const set = (next: number) => {
    const v = Math.max(0, Math.min(1, next));
    // No buzzing while live: the mic would pick it up
    if (scene.mode !== LIVE && Math.round(v * 30) !== Math.round(scene[key] * 30)) {
      void Haptics.selectionAsync();
    }
    scene[key] = v;
    onLevels();
  };
  const drag = (e: GestureResponderEvent) =>
    set((e.nativeEvent.pageX - box[0] - BAR_PAD) / (box[2] - box[0] - 2 * BAR_PAD));
  const drop = () => {
    scene.dragging = -1;
    setValue(scene[key]);
  };

  return (
    <View
      style={at(box)}
      accessible
      accessibilityRole="adjustable"
      accessibilityLabel={label}
      accessibilityValue={{ min: 0, max, now: Math.round(value * max) }}
      accessibilityActions={[{ name: 'increment' }, { name: 'decrement' }]}
      onAccessibilityAction={(e) => {
        set(scene[key] + (e.nativeEvent.actionName === 'increment' ? 0.05 : -0.05));
        setValue(scene[key]);
      }}
      onStartShouldSetResponder={() => true}
      onResponderTerminationRequest={() => false}
      onResponderGrant={(e) => {
        scene.dragging = index;
        drag(e);
      }}
      onResponderMove={drag}
      onResponderRelease={drop}
      onResponderTerminate={drop}
    />
  );
}

const styles = StyleSheet.create({ fill: { flex: 1, backgroundColor: '#171717' } });
