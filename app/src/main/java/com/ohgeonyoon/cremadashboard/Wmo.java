package com.ohgeonyoon.cremadashboard;

/** WMO weather code (Open-Meteo) → Korean text + icon type. */
public final class Wmo {

    public static final int ICON_SUN = 0;
    public static final int ICON_MOON = 1;
    public static final int ICON_PARTLY = 2;
    public static final int ICON_CLOUD = 3;
    public static final int ICON_FOG = 4;
    public static final int ICON_RAIN = 5;
    public static final int ICON_SNOW = 6;
    public static final int ICON_THUNDER = 7;

    private Wmo() {
    }

    public static String text(int code) {
        switch (code) {
            case 0: return "맑음";
            case 1: return "대체로 맑음";
            case 2: return "구름 많음";
            case 3: return "흐림";
            case 45:
            case 48: return "안개";
            case 51: return "약한 이슬비";
            case 53: return "이슬비";
            case 55: return "진한 이슬비";
            case 56:
            case 57: return "어는 이슬비";
            case 61: return "약한 비";
            case 63: return "비";
            case 65: return "강한 비";
            case 66:
            case 67: return "어는 비";
            case 71: return "약한 눈";
            case 73: return "눈";
            case 75: return "강한 눈";
            case 77: return "싸락눈";
            case 80: return "약한 소나기";
            case 81: return "소나기";
            case 82: return "강한 소나기";
            case 85: return "약한 눈 소나기";
            case 86: return "눈 소나기";
            case 95: return "천둥번개";
            case 96:
            case 99: return "천둥번개·우박";
            default: return "날씨 —";
        }
    }

    /** Compact Korean label for the 7-day forecast rows (fits a narrow column). */
    public static String shortText(int code) {
        switch (code) {
            case 0: return "맑음";
            case 1: return "구름조금";
            case 2: return "구름많음";
            case 3: return "흐림";
            case 45:
            case 48: return "안개";
            case 51:
            case 53:
            case 55:
            case 56:
            case 57: return "이슬비";
            case 61:
            case 63:
            case 65:
            case 66:
            case 67: return "비";
            case 71:
            case 73:
            case 75:
            case 77: return "눈";
            case 80:
            case 81:
            case 82: return "소나기";
            case 85:
            case 86: return "눈소나기";
            case 95:
            case 96:
            case 99: return "천둥번개";
            default: return "—";
        }
    }

    public static int icon(int code, int isDay) {
        if (code == 0) {
            return isDay == 0 ? ICON_MOON : ICON_SUN;
        }
        if (code == 1 || code == 2) {
            return ICON_PARTLY;
        }
        if (code == 3) {
            return ICON_CLOUD;
        }
        if (code == 45 || code == 48) {
            return ICON_FOG;
        }
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) {
            return ICON_RAIN;
        }
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) {
            return ICON_SNOW;
        }
        if (code >= 95) {
            return ICON_THUNDER;
        }
        return ICON_CLOUD;
    }

    /** Korean 8-point compass for wind direction in degrees. */
    public static String windName(int deg) {
        if (deg < 0) {
            return "";
        }
        String[] names = {"북", "북동", "동", "남동", "남", "남서", "서", "북서"};
        int idx = (int) Math.round(deg / 45.0);
        idx = ((idx % 8) + 8) % 8;
        return names[idx];
    }

    public static String pm10Grade(double v) {
        if (Double.isNaN(v)) return "";
        if (v <= 30) return "좋음";
        if (v <= 80) return "보통";
        if (v <= 150) return "나쁨";
        return "매우나쁨";
    }

    public static String pm25Grade(double v) {
        if (Double.isNaN(v)) return "";
        if (v <= 15) return "좋음";
        if (v <= 35) return "보통";
        if (v <= 75) return "나쁨";
        return "매우나쁨";
    }

    public static String uvGrade(double v) {
        if (Double.isNaN(v)) return "";
        if (v < 3) return "낮음";
        if (v < 6) return "보통";
        if (v < 8) return "높음";
        if (v < 11) return "매우높음";
        return "위험";
    }
}
