package com.zerok.lighthub.watch;

import com.huawei.watch.kit.hiwear.HiWear;
import com.huawei.watch.kit.hiwear.HiWearException;
import com.huawei.watch.kit.hiwear.p2p.HiWearMessage;
import com.huawei.watch.kit.hiwear.p2p.P2pClient;
import com.huawei.watch.kit.hiwear.p2p.Receiver;
import ohos.aafwk.ability.Ability;
import ohos.aafwk.content.Intent;
import ohos.agp.colors.RgbColor;
import ohos.agp.components.Button;
import ohos.agp.components.Component;
import ohos.agp.components.ComponentContainer;
import ohos.agp.components.DirectionalLayout;
import ohos.agp.components.ScrollView;
import ohos.agp.components.Slider;
import ohos.agp.components.Text;
import ohos.agp.components.element.ShapeElement;
import ohos.agp.utils.Color;
import ohos.agp.utils.LayoutAlignment;
import ohos.agp.utils.TextAlignment;
import ohos.app.dispatcher.task.Revocable;
import ohos.utils.zson.ZSONArray;
import ohos.utils.zson.ZSONObject;

import java.nio.charset.StandardCharsets;

/**
 * Wrist remote. Talks to 元火摄影箱 on the phone over Wear Engine P2P; the phone drives the lights.
 * Request: {"op":"list"|"plan"|"power"|"brightness"|"kelvin","id":..,"value":..}
 * Reply: a JSON snapshot {"message","lights":[..],"plans":[..]} split into "i/n\n<part>" messages (1 KB cap).
 */
public class HiWearMainAbility extends Ability {
    private static final String PHONE_PACKAGE = "com.zerok.lighthub";
    // SHA-256 of the phone APK's signing cert, no colons. This is the debug keystore; swap for release signing.
    private static final String PHONE_FINGERPRINT = "2346AA1378456DF43867631EF43594373585D4EF17FD56C098BCE857DD3FC9D3";
    private static final int SEND_OK = 207;
    private static final int PAD = 56;

    private P2pClient p2p;
    private final Receiver receiver = this::onMessage;
    private ScrollView scroll;
    private DirectionalLayout column;
    private ZSONObject snapshot;
    private String selected;
    private boolean busy;
    private Revocable timeout;
    private final StringBuilder pending = new StringBuilder();
    private int nextPart;

    @Override
    public void onStart(Intent intent) {
        super.onStart(intent);
        column = new DirectionalLayout(this);
        column.setOrientation(Component.VERTICAL);
        column.setAlignment(LayoutAlignment.HORIZONTAL_CENTER);
        column.setPadding(PAD, PAD + 24, PAD, PAD + 48);
        scroll = new ScrollView(this);
        scroll.setBackground(fill(0, 0, 0, 0));
        scroll.addComponent(column, new ComponentContainer.LayoutConfig(
                ComponentContainer.LayoutConfig.MATCH_PARENT, ComponentContainer.LayoutConfig.MATCH_CONTENT));
        setUIContent(scroll);
        try {
            p2p = HiWear.getP2pClient(this);
            p2p.setPeerPkgName(PHONE_PACKAGE);
            p2p.setPeerFingerPrint(PHONE_FINGERPRINT);
            p2p.registerReceiver(receiver);
        } catch (HiWearException e) {
            p2p = null;
        }
        request(op("list"));
    }

    @Override
    public void onStop() {
        if (p2p != null) {
            try {
                p2p.unregisterReceiver(receiver);
            } catch (HiWearException ignored) {
                // Process is going away anyway.
            }
        }
        super.onStop();
    }

    @Override
    protected void onBackPressed() {
        if (selected != null && !busy) {
            selected = null;
            render();
        } else {
            super.onBackPressed();
        }
    }

    private static ZSONObject op(String name) {
        ZSONObject request = new ZSONObject();
        request.put("op", name);
        return request;
    }

    private void request(ZSONObject body) {
        if (busy) return;
        if (p2p == null) {
            problem("此手表不支持 Wear Engine");
            return;
        }
        busy = true;
        setEnabled(false);
        timeout = getUITaskDispatcher().delayDispatch(() -> problem("手机未响应。请在手机「元火摄影箱 → 设置」开启腕上遥控"), 20_000);
        HiWearMessage message = new HiWearMessage.Builder()
                .setPayload(ZSONObject.toZSONString(body).getBytes(StandardCharsets.UTF_8)).build();
        try {
            p2p.send(message, code -> {
                if (code != SEND_OK) getUITaskDispatcher().asyncDispatch(() -> problem("发送失败（" + code + "），请确认手表已连接手机"));
            });
        } catch (HiWearException e) {
            problem("发送失败，请确认手表已连接手机");
        }
    }

    private void onMessage(HiWearMessage message) {
        byte[] data = message.getData();
        if (data == null) return;
        String text = new String(data, StandardCharsets.UTF_8);
        getUITaskDispatcher().asyncDispatch(() -> assemble(text));
    }

    private void assemble(String text) {
        int newline = text.indexOf('\n');
        if (newline < 0) return;
        String[] header = text.substring(0, newline).split("/");
        int index;
        int total;
        try {
            index = Integer.parseInt(header[0]);
            total = Integer.parseInt(header[1]);
        } catch (RuntimeException e) {
            return;
        }
        if (index == 0) {
            pending.setLength(0);
            nextPart = 0;
        }
        if (index != nextPart) {
            // Lost a piece; wait for the next complete reply.
            pending.setLength(0);
            nextPart = 0;
            return;
        }
        pending.append(text.substring(newline + 1));
        nextPart++;
        if (nextPart < total) return;
        ZSONObject reply;
        try {
            reply = ZSONObject.stringToZSON(pending.toString());
        } catch (RuntimeException e) {
            return;
        }
        pending.setLength(0);
        nextPart = 0;
        if (reply == null || reply.getZSONArray("lights") == null || reply.getZSONArray("plans") == null) return;
        if (timeout != null) timeout.revoke();
        busy = false;
        snapshot = reply;
        render();
    }

    private void problem(String message) {
        if (timeout != null) timeout.revoke();
        busy = false;
        column.removeAllComponents();
        label("腕上灯控", 30);
        label(message, 22);
        button("重试", () -> request(op("list")));
    }

    private void render() {
        column.removeAllComponents();
        ZSONArray lights = snapshot.getZSONArray("lights");
        ZSONObject light = null;
        for (int i = 0; i < lights.size(); i++) {
            if (lights.getZSONObject(i).getString("id").equals(selected)) light = lights.getZSONObject(i);
        }
        label(light != null ? light.getString("name") : "腕上灯控", 30);
        String message = snapshot.getString("message");
        if (message != null && !message.isEmpty()) label(message, 22);
        if (light == null) {
            selected = null;
            if (lights.isEmpty()) label("请在手机上添加灯具", 22);
            for (int i = 0; i < lights.size(); i++) {
                ZSONObject lamp = lights.getZSONObject(i);
                button(lamp.getString("name"), () -> {
                    selected = lamp.getString("id");
                    render();
                });
            }
            ZSONArray plans = snapshot.getZSONArray("plans");
            if (!plans.isEmpty()) label("场景与快捷操作", 22);
            for (int i = 0; i < plans.size(); i++) {
                ZSONObject plan = plans.getZSONObject(i);
                button(plan.getString("name"), () -> {
                    ZSONObject body = op("plan");
                    body.put("id", plan.getString("id"));
                    request(body);
                });
            }
        } else {
            if (light.getBooleanValue("dim")) {
                String power = light.getString("power");
                label("开关 · " + ("ON".equals(power) ? "开" : "OFF".equals(power) ? "关" : "未知"), 22);
                button("开灯", () -> set("power", 1));
                button("关灯", () -> set("power", 0));
                int brightness = light.containsKey("brightness") ? light.getIntValue("brightness") / 10 : -1;
                slider("亮度", "%", 0, 100, brightness, value -> set("brightness", value * 10));
            }
            if (light.getBooleanValue("cct")) {
                int kelvin = light.containsKey("kelvin") ? light.getIntValue("kelvin") : -1;
                slider("色温", " K", light.getIntValue("min"), light.getIntValue("max"), kelvin, value -> set("kelvin", value));
            }
            button("返回灯具", () -> {
                selected = null;
                render();
            });
        }
        button("刷新状态", () -> request(op("list")));
        if (light == null) scroll.scrollTo(0, 0);
    }

    private void set(String name, int value) {
        ZSONObject body = op(name);
        body.put("id", selected);
        body.put("value", value);
        request(body);
    }

    private interface IntAction {
        void run(int value);
    }

    private void slider(String name, String unit, int min, int max, int current, IntAction send) {
        boolean known = current >= min && current <= max;
        Text caption = label(name + "  " + (known ? current + unit : "未知"), 22);
        Slider bar = new Slider(this);
        bar.setMinValue(min);
        bar.setMaxValue(max);
        bar.setProgressValue(known ? current : min);
        bar.setValueChangedListener(new Slider.ValueChangedListener() {
            @Override
            public void onProgressUpdated(Slider slider, int value, boolean fromUser) {
                if (fromUser) caption.setText(name + "  " + value + unit);
            }

            @Override
            public void onTouchStart(Slider slider) {
            }

            @Override
            public void onTouchEnd(Slider slider) {
            }
        });
        column.addComponent(bar, row(64));
        button("应用" + name, () -> send.run(bar.getProgress()));
    }

    private Text label(String value, int size) {
        Text text = new Text(this);
        text.setText(value);
        text.setTextSize(size, Text.TextSizeType.FP);
        text.setTextColor(Color.WHITE);
        text.setMultipleLine(true);
        text.setTextAlignment(TextAlignment.CENTER);
        column.addComponent(text, row(ComponentContainer.LayoutConfig.MATCH_CONTENT));
        return text;
    }

    private void button(String value, Runnable click) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(22, Text.TextSizeType.FP);
        button.setTextColor(Color.WHITE);
        button.setTextAlignment(TextAlignment.CENTER);
        button.setPadding(16, 18, 16, 18);
        button.setBackground(fill(48, 48, 52, 48));
        button.setClickedListener(component -> {
            if (!busy) click.run();
        });
        column.addComponent(button, row(ComponentContainer.LayoutConfig.MATCH_CONTENT));
    }

    private void setEnabled(boolean enabled) {
        for (int i = 0; i < column.getChildCount(); i++) column.getComponentAt(i).setEnabled(enabled);
    }

    private static DirectionalLayout.LayoutConfig row(int height) {
        DirectionalLayout.LayoutConfig config =
                new DirectionalLayout.LayoutConfig(ComponentContainer.LayoutConfig.MATCH_PARENT, height);
        config.setMargins(0, 8, 0, 8);
        return config;
    }

    private static ShapeElement fill(int r, int g, int b, int radius) {
        ShapeElement element = new ShapeElement();
        element.setRgbColor(new RgbColor(r, g, b));
        element.setCornerRadius(radius);
        return element;
    }
}
