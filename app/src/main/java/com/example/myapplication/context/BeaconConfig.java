package com.example.myapplication.context;

/**
 * 등록한 비콘 하나.
 *
 * @param mac       비콘 MAC 주소 (대문자, 예: F0:F8:F2:04:52:C2)
 * @param place     이 비콘을 붙인 장소
 * @param threshold 이 세기(dBm)보다 강하게 잡히면 '들어섬' (문마다 벽·거리가 달라 비콘마다 따로 맞춘다)
 */
public record BeaconConfig(String mac, Place place, int threshold) {

    /** 저장 형식: MAC=장소=기준 */
    String encode() {
        return mac + "=" + place.name() + "=" + threshold;
    }

    static BeaconConfig decode(String s) {
        String[] parts = s.split("=");
        if (parts.length < 2) return null;
        int threshold = ContextStore.DEFAULT_RSSI_THRESHOLD;
        if (parts.length >= 3) {
            try {
                threshold = Integer.parseInt(parts[2]);
            } catch (NumberFormatException ignored) {
            }
        }
        return new BeaconConfig(parts[0], Place.fromName(parts[1]), threshold);
    }
}
