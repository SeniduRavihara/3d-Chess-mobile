import { StatusBar } from 'expo-status-bar';
import { StyleSheet, Text, View } from 'react-native';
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
    backgroundColor: '#fff',
    alignItems: 'center',
    justifyContent: 'center',
  },
});
