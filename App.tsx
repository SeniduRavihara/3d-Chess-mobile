import { StatusBar } from 'expo-status-bar';
import { StyleSheet, View } from 'react-native';
import Model3DScreen from './components/Model3DScreen';

export default function App() {
  return (
    <View style={styles.container}>
      {/* <Text>Open up App.tsx to start asdas on your app!</Text> */}
      <StatusBar style="auto" />
      <Model3DScreen />
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    backgroundColor: '#1a1a1a',
    alignItems: 'center',
    justifyContent: 'center',
    margin: 0,
    padding: 0
  },
});
