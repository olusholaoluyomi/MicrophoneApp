import * as Haptics from 'expo-haptics';
import { activateKeepAwakeAsync, deactivateKeepAwake } from 'expo-keep-awake';
import { StatusBar } from 'expo-status-bar';
import { useCallback, useEffect, useRef, useState } from 'react';
import { AccessibilityInfo, AppState, Linking } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';

import { askForMic, LiveMic, openBluetooth } from './modules/live-mic';
import { CONNECT, LIVE, READY, Scene } from './src/scene';
import { Stage } from './src/Stage';

const readLevel = () => LiveMic.level();

export default function App() {
  const [scene] = useState(() => new Scene());
  const [mode, setMode] = useState(CONNECT);
  const [speaker, setSpeaker] = useState('');
  const live = useRef(false);
  const busy = useRef(false);

  const say = useCallback(
    (words: string) => {
      scene.note(words);
      if (words) AccessibilityInfo.announceForAccessibility(words);
    },
    [scene],
  );

  const refresh = useCallback(() => {
    const name = LiveMic.speaker();
    const next = live.current ? LIVE : name === null ? CONNECT : READY;
    if ((next === LIVE) !== (scene.mode === LIVE)) scene.burst();
    scene.mode = next;
    scene.speaker = name ?? '';
    setMode(next);
    setSpeaker(name ?? '');
  }, [scene]);

  useEffect(() => {
    const change = LiveMic.addListener('onChange', (e) => {
      live.current = e.live;
      if (e.reason) say(e.reason);
      refresh();
    });
    const app = AppState.addEventListener('change', (state) => {
      if (state === 'active') refresh();
      if (state === 'background' && live.current) {
        say('Paused');
        void LiveMic.stop();
      }
    });
    void AccessibilityInfo.isReduceMotionEnabled().then((on) => {
      scene.calm = on;
    });
    refresh();
    return () => {
      change.remove();
      app.remove();
    };
  }, [scene, say, refresh]);

  useEffect(() => {
    if (mode !== LIVE) return;
    void activateKeepAwakeAsync('live');
    return () => {
      void deactivateKeepAwake('live');
    };
  }, [mode]);

  const onSpeaker = async () => {
    if (!(await openBluetooth())) say('Open Settings, then Bluetooth');
  };

  const onTalk = async () => {
    if (scene.inIntro()) return scene.skipIntro();
    if (busy.current) return;
    busy.current = true;
    try {
      void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Medium);
      if (live.current) {
        await LiveMic.stop();
      } else if (LiveMic.speaker() === null) {
        await onSpeaker();
      } else {
        const answer = await askForMic();
        if (answer === 'granted') {
          say(await LiveMic.start(scene.mic * 4, scene.echo));
        } else {
          say('Allow the microphone');
          if (answer === 'blocked') await Linking.openSettings();
        }
      }
    } finally {
      busy.current = false;
    }
  };

  return (
    <SafeAreaProvider>
      <StatusBar style="dark" />
      <Stage
        scene={scene}
        mode={mode}
        speaker={speaker}
        readLevel={readLevel}
        onTalk={onTalk}
        onSpeaker={onSpeaker}
        onHealth={() => say(LiveMic.health() || 'Go live, then hold here')}
        onLevels={() => LiveMic.setLevels(scene.mic * 4, scene.echo)}
      />
    </SafeAreaProvider>
  );
}
