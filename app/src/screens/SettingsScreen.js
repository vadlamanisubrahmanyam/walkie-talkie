import React, { useState } from "react";
import { View, Text, TextInput, Pressable, StyleSheet, Keyboard } from "react-native";
import { validateUserName } from "../utils/validation";

export default function SettingsScreen({ navigation, userName, setUserName }) {
  const [draft, setDraft] = useState(userName);
  const [error, setError] = useState(null);
  const [saved, setSaved] = useState(false);

  const save = () => {
    const check = validateUserName(draft);
    if (!check.valid) {
      setError(check.error);
      return;
    }
    Keyboard.dismiss();
    setUserName(check.value);
    setDraft(check.value);
    setSaved(true);
  };

  return (
    <View style={styles.container}>
      <Text style={styles.label}>Display name</Text>
      <TextInput
        style={[styles.input, error && styles.inputError]}
        value={draft}
        maxLength={20}
        onChangeText={(t) => {
          setDraft(t);
          setError(null);
          setSaved(false);
        }}
        returnKeyType="done"
        onSubmitEditing={save}
      />
      {error ? <Text style={styles.errorText}>{error}</Text> : null}
      {saved ? <Text style={styles.savedText}>Saved. New messages will use this name.</Text> : null}
      <Pressable style={styles.button} onPress={save}>
        <Text style={styles.buttonText}>Save</Text>
      </Pressable>

      <View style={styles.card}>
        <Text style={styles.cardTitle}>Connection mode</Text>
        <Text style={styles.cardBody}>
          Internet (Firebase relay) over WiFi or mobile data. Works between any
          Android phones/tablets on any network. Offline WiFi-Direct mode is
          planned for a later version.
        </Text>
      </View>

      <View style={styles.card}>
        <Text style={styles.cardTitle}>Build</Text>
        <Text style={styles.cardBody}>
          v0.2.0 — voice clips stored in Firestore (no Firebase Storage / no
          paid plan needed). If this text doesn't match, reinstall the latest APK.
        </Text>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, padding: 16, backgroundColor: "#fafafa" },
  label: { fontSize: 13, color: "#555", marginBottom: 6, fontWeight: "600" },
  input: {
    borderWidth: 1,
    borderColor: "#ccc",
    borderRadius: 8,
    padding: 10,
    backgroundColor: "#fff",
    marginBottom: 6,
    fontSize: 16,
  },
  inputError: { borderColor: "#c0392b" },
  errorText: { color: "#c0392b", fontSize: 13, marginBottom: 6 },
  savedText: { color: "#2e6e5e", fontSize: 13, marginBottom: 6 },
  button: {
    backgroundColor: "#2e6e5e",
    borderRadius: 8,
    padding: 12,
    alignItems: "center",
    marginBottom: 20,
  },
  buttonText: { color: "#fff", fontWeight: "700" },
  card: {
    borderWidth: 1,
    borderColor: "#ddd",
    borderRadius: 10,
    padding: 14,
    backgroundColor: "#fff",
    marginBottom: 12,
  },
  cardTitle: { fontWeight: "600", marginBottom: 6 },
  cardBody: { color: "#666", fontSize: 13, lineHeight: 18 },
});
