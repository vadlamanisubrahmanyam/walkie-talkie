import React, { useState } from "react";
import {
  View,
  Text,
  ScrollView,
  Pressable,
  TextInput,
  StyleSheet,
  Alert,
  ActivityIndicator,
  Keyboard,
} from "react-native";
import { createChannel, joinChannelByCode } from "../services/firestoreService";
import { validateChannelName, validateInviteCode, validateUserName, normalizeInviteCode } from "../utils/validation";
import { friendlyFirebaseError } from "../utils/firebaseErrors";
import { withTimeout } from "../utils/withTimeout";

const TIMEOUT_MSG = "Timed out talking to Firebase — check your WiFi/mobile data and that the Firestore database exists.";

export default function ChannelsScreen({ navigation, profile, channels, setChannels, setUserName }) {
  const { deviceId, userName } = profile;

  // --- First-run: a display name is required before create/join ----------
  const [nameDraft, setNameDraft] = useState("");
  const [nameError, setNameError] = useState(null);

  const [newChannelName, setNewChannelName] = useState("");
  const [createError, setCreateError] = useState(null);
  const [creating, setCreating] = useState(false);

  const [joinCode, setJoinCode] = useState("");
  const [joinError, setJoinError] = useState(null);
  const [joining, setJoining] = useState(false);

  const busy = creating || joining;
  const identity = { deviceId, userName };

  const openChannel = (channel) => navigation.navigate("Channel", { channel, userName, deviceId });

  const addChannel = (channel) => {
    setChannels([channel, ...channels.filter((c) => c.id !== channel.id)]);
  };

  const handleSaveName = () => {
    const check = validateUserName(nameDraft);
    if (!check.valid) {
      setNameError(check.error);
      return;
    }
    Keyboard.dismiss();
    setUserName(check.value);
  };

  const handleCreate = async () => {
    if (busy) return;
    const check = validateChannelName(newChannelName);
    if (!check.valid) {
      setCreateError(check.error);
      return;
    }
    Keyboard.dismiss();
    setCreateError(null);
    setCreating(true);
    try {
      const channel = await withTimeout(createChannel(check.value, identity), 20000, TIMEOUT_MSG);
      addChannel(channel);
      setNewChannelName("");
      Alert.alert("Channel created", `Invite code: ${channel.inviteCode}\n\nShare this code so others can join.`, [
        { text: "Open channel", onPress: () => openChannel(channel) },
      ]);
    } catch (e) {
      setCreateError(friendlyFirebaseError(e));
    } finally {
      setCreating(false);
    }
  };

  const handleJoin = async () => {
    if (busy) return;
    const check = validateInviteCode(joinCode);
    if (!check.valid) {
      setJoinError(check.error);
      return;
    }
    const existing = channels.find((c) => c.inviteCode === check.value);
    if (existing) {
      setJoinCode("");
      openChannel(existing);
      return;
    }
    Keyboard.dismiss();
    setJoinError(null);
    setJoining(true);
    try {
      const channel = await withTimeout(joinChannelByCode(check.value, identity), 20000, TIMEOUT_MSG);
      addChannel(channel);
      setJoinCode("");
      openChannel(channel);
    } catch (e) {
      setJoinError(e?.code === "app/code-not-found" ? e.message : friendlyFirebaseError(e));
    } finally {
      setJoining(false);
    }
  };

  const confirmRemove = (channel) => {
    Alert.alert("Remove channel?", `Remove "${channel.name}" from this phone? You can rejoin with code ${channel.inviteCode}.`, [
      { text: "Cancel", style: "cancel" },
      { text: "Remove", style: "destructive", onPress: () => setChannels(channels.filter((c) => c.id !== channel.id)) },
    ]);
  };

  if (!userName) {
    return (
      <ScrollView style={styles.container} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <Text style={styles.title}>Welcome to PocketPTT</Text>
        <Text style={styles.body}>Pick the name other people will see when you talk.</Text>
        <TextInput
          style={[styles.input, nameError && styles.inputError]}
          placeholder="Your name (e.g. Subbu)"
          value={nameDraft}
          onChangeText={(t) => {
            setNameDraft(t);
            if (nameError) setNameError(null);
          }}
          maxLength={20}
          autoFocus
          returnKeyType="done"
          onSubmitEditing={handleSaveName}
        />
        {nameError ? <Text style={styles.errorText}>{nameError}</Text> : null}
        <Pressable style={[styles.button, !nameDraft.trim() && styles.buttonDisabled]} onPress={handleSaveName}>
          <Text style={styles.buttonText}>Continue</Text>
        </Pressable>
      </ScrollView>
    );
  }

  return (
    // keyboardShouldPersistTaps="handled": without it, the first tap on
    // Create/Join while the keyboard is open only closes the keyboard and the
    // button press is swallowed — which looks exactly like a dead button.
    <ScrollView style={styles.container} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
      <Text style={styles.greeting}>Signed in as {userName}</Text>

      <View style={styles.card}>
        <Text style={styles.formLabel}>Create a channel</Text>
        <TextInput
          style={[styles.input, createError && styles.inputError]}
          placeholder="Channel name (e.g. Family)"
          value={newChannelName}
          onChangeText={(t) => {
            setNewChannelName(t);
            if (createError) setCreateError(null);
          }}
          editable={!busy}
          maxLength={30}
          returnKeyType="done"
          onSubmitEditing={handleCreate}
        />
        {createError ? <Text style={styles.errorText}>{createError}</Text> : null}
        <Pressable
          style={[styles.button, (busy || !newChannelName.trim()) && styles.buttonDisabled]}
          onPress={handleCreate}
          disabled={busy}
        >
          {creating ? <ActivityIndicator color="#fff" /> : <Text style={styles.buttonText}>Create</Text>}
        </Pressable>
      </View>

      <View style={styles.card}>
        <Text style={styles.formLabel}>Join by invite code</Text>
        <TextInput
          style={[styles.input, styles.codeInput, joinError && styles.inputError]}
          placeholder="e.g. 7QK4LM"
          autoCapitalize="characters"
          autoCorrect={false}
          value={joinCode}
          onChangeText={(t) => {
            setJoinCode(normalizeInviteCode(t));
            if (joinError) setJoinError(null);
          }}
          editable={!busy}
          maxLength={6}
          returnKeyType="go"
          onSubmitEditing={handleJoin}
        />
        {joinError ? <Text style={styles.errorText}>{joinError}</Text> : null}
        <Pressable
          style={[styles.button, (busy || joinCode.length !== 6) && styles.buttonDisabled]}
          onPress={handleJoin}
          disabled={busy}
        >
          {joining ? <ActivityIndicator color="#fff" /> : <Text style={styles.buttonText}>Join</Text>}
        </Pressable>
      </View>

      <Text style={styles.sectionTitle}>My channels</Text>
      {channels.length === 0 ? (
        <Text style={styles.empty}>No channels yet — create or join one above.</Text>
      ) : (
        channels.map((item) => (
          <Pressable
            key={item.id}
            style={styles.channelRow}
            onPress={() => openChannel(item)}
            onLongPress={() => confirmRemove(item)}
          >
            <Text style={styles.channelName}>{item.name}</Text>
            <Text style={styles.channelMeta}>Invite code: {item.inviteCode}  ·  long-press to remove</Text>
          </Pressable>
        ))
      )}
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: "#fafafa" },
  content: { padding: 16, paddingBottom: 40 },
  title: { fontSize: 22, fontWeight: "700", marginBottom: 8, marginTop: 20 },
  body: { color: "#555", marginBottom: 16 },
  greeting: { color: "#666", marginBottom: 12 },
  card: {
    backgroundColor: "#fff",
    borderRadius: 10,
    borderWidth: 1,
    borderColor: "#e2e2e2",
    padding: 14,
    marginBottom: 14,
  },
  sectionTitle: { fontSize: 16, fontWeight: "700", marginTop: 6, marginBottom: 8 },
  channelRow: {
    padding: 14,
    borderRadius: 10,
    backgroundColor: "#fff",
    borderWidth: 1,
    borderColor: "#ddd",
    marginBottom: 8,
  },
  channelName: { fontSize: 16, fontWeight: "600" },
  channelMeta: { fontSize: 12, color: "#777", marginTop: 2 },
  empty: { color: "#888", paddingVertical: 20, textAlign: "center" },
  formLabel: { fontSize: 13, color: "#555", marginBottom: 6, fontWeight: "600" },
  input: {
    borderWidth: 1,
    borderColor: "#ccc",
    borderRadius: 8,
    padding: 10,
    backgroundColor: "#fff",
    marginBottom: 6,
    fontSize: 16,
  },
  codeInput: { letterSpacing: 4, fontWeight: "700" },
  inputError: { borderColor: "#c0392b" },
  errorText: { color: "#c0392b", fontSize: 13, marginBottom: 8 },
  button: {
    backgroundColor: "#2e6e5e",
    borderRadius: 8,
    padding: 12,
    alignItems: "center",
    minHeight: 46,
    justifyContent: "center",
  },
  buttonDisabled: { opacity: 0.55 },
  buttonText: { color: "#fff", fontWeight: "700", fontSize: 15 },
});
