package com.example.aiot;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MqttManager {

    public interface Listener {
        void onConnected();
        void onDisconnected();
        void onTelemetry(JSONObject j);
        void onDeviceState(JSONObject j);
        void onError(String err);
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private MqttClient client;
    private Listener listener;

    public MqttManager(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public boolean isConnected() {
        return client != null && client.isConnected();
    }

    public void connect(String brokerUri) {
        io.execute(() -> {
            try {
                // Ví dụ brokerUri: "tcp://192.168.1.50:1883"
                String clientId = "aiot-android-" + UUID.randomUUID();
                client = new MqttClient(brokerUri, clientId, new MemoryPersistence());

                MqttConnectOptions opt = new MqttConnectOptions();
                opt.setAutomaticReconnect(true);
                opt.setCleanSession(true);
                opt.setConnectionTimeout(6);
                opt.setKeepAliveInterval(30);

                client.setCallback(new MqttCallbackExtended() {
                    @Override
                    public void connectComplete(boolean reconnect, String serverURI) {
                        main.post(() -> { if (listener != null) listener.onConnected(); });
                        // subscribe sau khi connect
                        subscribe(AppPrefs.topicTelemetry(), 0);
                        subscribe(AppPrefs.topicDeviceState(), 0);
                    }

                    @Override
                    public void connectionLost(Throwable cause) {
                        main.post(() -> { if (listener != null) listener.onDisconnected(); });
                    }

                    @Override
                    public void messageArrived(String topic, MqttMessage message) {
                        String s = new String(message.getPayload(), StandardCharsets.UTF_8);
                        try {
                            JSONObject j = new JSONObject(s);
                            if (topic.equals(AppPrefs.topicTelemetry())) {
                                main.post(() -> { if (listener != null) listener.onTelemetry(j); });
                            } else if (topic.equals(AppPrefs.topicDeviceState())) {
                                main.post(() -> { if (listener != null) listener.onDeviceState(j); });
                            }
                        } catch (Exception e) {
                            main.post(() -> { if (listener != null) listener.onError("Bad JSON: " + e.getMessage()); });
                        }
                    }

                    @Override
                    public void deliveryComplete(IMqttDeliveryToken token) { }
                });

                client.connect(opt);
                // connectComplete sẽ tự chạy -> subscribe

            } catch (Exception e) {
                main.post(() -> { if (listener != null) listener.onError("MQTT connect fail: " + e.getMessage()); });
            }
        });
    }

    private void subscribe(String topic, int qos) {
        io.execute(() -> {
            try {
                if (client != null && client.isConnected()) client.subscribe(topic, qos);
            } catch (Exception e) {
                main.post(() -> { if (listener != null) listener.onError("Subscribe fail: " + e.getMessage()); });
            }
        });
    }

    public void publishCmd(JSONObject j) {
        io.execute(() -> {
            try {
                if (client == null || !client.isConnected()) return;
                byte[] payload = j.toString().getBytes(StandardCharsets.UTF_8);
                MqttMessage m = new MqttMessage(payload);
                m.setQos(0);
                m.setRetained(false);
                client.publish(AppPrefs.topicCmd(), m);
            } catch (Exception e) {
                main.post(() -> { if (listener != null) listener.onError("Publish fail: " + e.getMessage()); });
            }
        });
    }

    public void disconnect() {
        io.execute(() -> {
            try {
                if (client != null) {
                    if (client.isConnected()) client.disconnect();
                    client.close();
                }
            } catch (Exception ignored) { }
            client = null;
        });
    }
}
