import React, { useEffect, useState, useCallback } from "react";
import { View, ActivityIndicator, Pressable, Text } from "react-native";
import { NavigationContainer } from "@react-navigation/native";
import { createNativeStackNavigator } from "@react-navigation/native-stack";
import { StatusBar } from "expo-status-bar";

import ChannelsScreen from "./src/screens/ChannelsScreen";
import ChannelScreen from "./src/screens/ChannelScreen";
import SettingsScreen from "./src/screens/SettingsScreen";
import { loadState, saveState } from "./src/services/localStore";

const Stack = createNativeStackNavigator();

export default function App() {
  // No Firebase Auth in v1: identity is a random per-install deviceId plus a
  // display name, both persisted on the device along with joined channels.
  const [state, setState] = useState(null);

  useEffect(() => {
    loadState().then(setState);
  }, []);

  const update = useCallback((patch) => {
    setState((prev) => {
      const next = { ...prev, ...patch };
      saveState(next);
      return next;
    });
  }, []);

  if (!state) {
    return (
      <View style={{ flex: 1, alignItems: "center", justifyContent: "center", backgroundColor: "#fafafa" }}>
        <ActivityIndicator size="large" color="#2e6e5e" />
      </View>
    );
  }

  const profile = { deviceId: state.deviceId, userName: state.userName };

  return (
    <NavigationContainer>
      <StatusBar style="dark" />
      <Stack.Navigator>
        <Stack.Screen
          name="Channels"
          options={({ navigation }) => ({
            title: "PocketPTT",
            headerRight: state.userName
              ? () => (
                  <Pressable onPress={() => navigation.navigate("Settings")} hitSlop={12}>
                    <Text style={{ color: "#2e6e5e", fontWeight: "700", fontSize: 15 }}>Settings</Text>
                  </Pressable>
                )
              : undefined,
          })}
        >
          {(props) => (
            <ChannelsScreen
              {...props}
              profile={profile}
              channels={state.channels}
              setChannels={(channels) => update({ channels })}
              setUserName={(userName) => update({ userName })}
            />
          )}
        </Stack.Screen>
        <Stack.Screen
          name="Channel"
          component={ChannelScreen}
          options={({ route }) => ({ title: route.params.channel.name })}
        />
        <Stack.Screen name="Settings" options={{ title: "Settings" }}>
          {(props) => (
            <SettingsScreen {...props} userName={state.userName} setUserName={(userName) => update({ userName })} />
          )}
        </Stack.Screen>
      </Stack.Navigator>
    </NavigationContainer>
  );
}
