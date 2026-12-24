import { LogBox, StyleSheet, View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import Model3DScreen from './components/Model3DScreen';

LogBox.ignoreLogs([
  "EXGL: gl.pixelStorei() doesn't support this parameter yet!",
  'THREE.WebGLRenderer: WEBGL_lose_context extension not supported.',
  'WARNING: Multiple instances of Three.js being imported.',
]);

// Filter benign native WebGL / EXGL compatibility logs
const origLog = console.log;
console.log = (...args: any[]) => {
  if (typeof args[0] === 'string' && args[0].includes("EXGL: gl.pixelStorei() doesn't support this parameter yet!")) {
    return;
  }
  origLog(...args);
};

export default function App() {
  return (
    <SafeAreaProvider>
      <View style={styles.container}>
        <Model3DScreen />
      </View>
    </SafeAreaProvider>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    backgroundColor: '#1a1a1a',
    margin: 0,
    padding: 0
  },
});
