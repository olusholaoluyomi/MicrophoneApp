import { NativeModule, requireNativeModule } from 'expo';
import { Linking, PermissionsAndroid, Platform } from 'react-native';

export type LiveMicChange = { live: boolean; reason: string };

declare class LiveMicModule extends NativeModule<{ onChange: (e: LiveMicChange) => void }> {
  speaker(): string | null;
  level(): number;
  health(): string;
  setLevels(gain: number, guard: number): void;
  /** Resolves to '' when live, or a short reason to show. */
  start(gain: number, guard: number): Promise<string>;
  stop(): Promise<void>;
  requestPermission(): Promise<boolean>; // iOS only
}

export const LiveMic = requireNativeModule<LiveMicModule>('LiveMic');

/** 'blocked' means the phone will not ask again, so only its Settings can allow the mic. */
export async function askForMic(): Promise<'granted' | 'denied' | 'blocked'> {
  if (Platform.OS === 'android') {
    const answer = await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.RECORD_AUDIO);
    if (answer === PermissionsAndroid.RESULTS.GRANTED) return 'granted';
    return answer === PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN ? 'blocked' : 'denied';
  }
  return (await LiveMic.requestPermission()) ? 'granted' : 'blocked';
}

/** Opens Bluetooth settings where allowed. Apple does not let apps do this, so returns false there. */
export async function openBluetooth(): Promise<boolean> {
  if (Platform.OS !== 'android') return false;
  await Linking.sendIntent('android.settings.BLUETOOTH_SETTINGS');
  return true;
}
