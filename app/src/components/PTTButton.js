import React, { useRef } from "react";
import { Pressable, Text, StyleSheet, Animated } from "react-native";

// Press-and-hold to talk, release to send.
//
// The parent owns all state (`mode`). This component only reports raw
// press-in / press-out events. The previous version gated onPressOut on a
// React state flag set in onPressIn; on a quick press the release fired
// before that state re-rendered, onStop was never called, and the button
// stayed stuck in "recording" for good.
export default function PTTButton({ onPressIn, onPressOut, mode, disabled, secondsLeft }) {
  const scale = useRef(new Animated.Value(1)).current;
  const recording = mode === "recording";

  const handleIn = () => {
    if (disabled) return;
    Animated.spring(scale, { toValue: 1.08, useNativeDriver: true }).start();
    onPressIn();
  };
  const handleOut = () => {
    Animated.spring(scale, { toValue: 1, useNativeDriver: true }).start();
    onPressOut();
  };

  let label = "HOLD\nTO TALK";
  if (mode === "starting") label = "GET\nREADY…";
  if (recording) label = secondsLeft <= 10 ? `RELEASE\nTO SEND\n${secondsLeft}s` : "RELEASE\nTO SEND";
  if (mode === "sending") label = "SENDING…";

  return (
    <Animated.View style={{ transform: [{ scale }] }}>
      <Pressable
        onPressIn={handleIn}
        onPressOut={handleOut}
        disabled={disabled}
        accessibilityRole="button"
        accessibilityLabel="Push to talk"
        style={[styles.btn, recording && styles.btnActive, disabled && styles.btnDisabled]}
      >
        <Text style={[styles.label, recording && styles.labelActive]}>{label}</Text>
      </Pressable>
    </Animated.View>
  );
}

const styles = StyleSheet.create({
  btn: {
    width: 170,
    height: 170,
    borderRadius: 85,
    borderWidth: 3,
    borderColor: "#1c1c1c",
    alignItems: "center",
    justifyContent: "center",
    backgroundColor: "#fff",
  },
  btnActive: { backgroundColor: "#c0392b", borderColor: "#c0392b" },
  btnDisabled: { opacity: 0.4 },
  label: { textAlign: "center", fontWeight: "700", fontSize: 15, color: "#1c1c1c" },
  labelActive: { color: "#fff" },
});
