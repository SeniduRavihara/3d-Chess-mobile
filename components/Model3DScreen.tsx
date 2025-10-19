import { Canvas } from "@react-three/fiber/native";
import useControls from "r3f-native-orbitcontrols";
import React, { Suspense, useState } from "react";
import { StyleSheet, Text, View } from "react-native";
import Model from "./Model";
import Loader from "./Loader";
import Trigger from "./Trigger";

const Model3DScreen = () => {
  const [OrbitControls, events] = useControls();
  const [loading, setLoading] = useState<boolean>(false);

  return (
    <View style={styles.container}>
      <View style={styles.modelContainer} {...events}>
        {loading && <Loader />}
        <Canvas events={null as any}>
          <OrbitControls enablePan={false} />
          <directionalLight position={[1, 0, 0]} args={["white", 5]} />
          <directionalLight position={[-1, 0, 0]} args={["white", 5]} />
          <directionalLight position={[0, 0, 1]} args={["white", 5]} />
          <directionalLight position={[0, 0, -1]} args={["white", 5]} />
          <directionalLight position={[0, 1, 0]} args={["white", 5]} />
          <directionalLight position={[0, -1, 0]} args={["white", 5]} />
          <Suspense fallback={<Trigger setLoading={setLoading} />}>
            <Model />
          </Suspense>
        </Canvas>
      </View>
      <View style={styles.bottomContainer}>
        <View style={styles.textContainer}>
          <Text style={styles.textTitle}>3D Chess Board</Text>
          <Text style={styles.textPrice}>Interactive View</Text>
          <Text style={styles.text}>
            Rotate and zoom the 3D chess board using touch gestures. 
            Pinch to zoom and drag to rotate the view.
          </Text>
        </View>
      </View>
    </View>
  );
};

export default Model3DScreen;

const styles = StyleSheet.create({
  container: {
    flex: 1,
    backgroundColor: "#F6F7FB",
  },
  modelContainer: {
    flex: 2,
  },
  bottomContainer: {
    flex: 1,
    backgroundColor: "white",
    justifyContent: "space-between",
    borderTopLeftRadius: 30,
    borderTopRightRadius: 30,
  },
  textContainer: {
    margin: 20,
    marginBottom: 0,
  },
  textTitle: {
    fontSize: 28,
    color: "#051E47",
    fontWeight: "bold",
  },
  textPrice: {
    fontSize: 28,
    color: "#3F6900",
    fontWeight: "bold",
  },
  text: {
    color: "black",
    fontSize: 16,
    textAlign: "justify",
    marginVertical: 10,
  },
});