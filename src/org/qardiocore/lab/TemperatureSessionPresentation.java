package org.qardiocore.lab;

import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Device-reported thermometer readings and unit-safe per-session statistics. */
public final class TemperatureSessionPresentation {
    public static final class Summary {
        public final int totalCount;
        public final int includedCount;
        public final double meanCelsius;
        public final double medianCelsius;

        private Summary(int totalCount, List<Double> valuesCelsius) {
            this.totalCount = totalCount;
            this.includedCount = valuesCelsius.size();
            if (valuesCelsius.isEmpty()) {
                meanCelsius = Double.NaN;
                medianCelsius = Double.NaN;
            } else {
                double sum = 0;
                for (Double value : valuesCelsius) sum += value;
                meanCelsius = sum / valuesCelsius.size();
                int middle = valuesCelsius.size() / 2;
                medianCelsius = valuesCelsius.size() % 2 == 0
                        ? (valuesCelsius.get(middle - 1) + valuesCelsius.get(middle)) / 2.0
                        : valuesCelsius.get(middle);
            }
        }

        public String describe() {
            if (includedCount == 0) {
                return totalCount == 0 ? "No readings in this session yet."
                        : "Average and median unavailable; no readings have a supported C/F unit.";
            }
            String prefix = includedCount == totalCount ? ""
                    : "Statistics use " + includedCount + " of " + totalCount + " readings with C/F units. ";
            return prefix + String.format(Locale.ROOT,
                    "Mean %.1f °C · Median %.1f °C (%d same-session device readings shown; F converted to C). Not a clinical average.",
                    meanCelsius, medianCelsius, includedCount);
        }
    }

    public static String readingLabel(JSONObject fact) {
        JSONObject values = fact == null ? null : fact.optJSONObject("values");
        if (values == null || !hasNumber(values, "temperature")) return "Temperature value unavailable";
        double value = values.optDouble("temperature", Double.NaN);
        String unit = unit(values.optString("unit", ""));
        if (unit.equals("C")) return String.format(Locale.ROOT, "%.1f °C", value);
        if (unit.equals("F")) return String.format(Locale.ROOT, "%.1f °F", value);
        return String.format(Locale.ROOT, "%.1f %s · source unit not verified", value,
                values.optString("unit", "unit not stated"));
    }

    public static Summary summarize(List<JSONObject> facts) {
        List<Double> celsius = new ArrayList<>();
        int total = facts == null ? 0 : facts.size();
        if (facts != null) for (JSONObject fact : facts) {
            JSONObject values = fact == null ? null : fact.optJSONObject("values");
            if (values == null || !hasNumber(values, "temperature")) continue;
            double value = values.optDouble("temperature", Double.NaN);
            String unit = unit(values.optString("unit", ""));
            if (unit.equals("C")) celsius.add(value);
            else if (unit.equals("F")) celsius.add((value - 32.0) * 5.0 / 9.0);
        }
        Collections.sort(celsius);
        return new Summary(total, celsius);
    }

    private static boolean hasNumber(JSONObject values, String key) {
        if (!values.has(key) || values.isNull(key)) return false;
        Object value = values.opt(key);
        if (!(value instanceof Number)) return false;
        double number = ((Number) value).doubleValue();
        return !Double.isNaN(number) && !Double.isInfinite(number);
    }

    private static String unit(String value) {
        if (value == null) return "";
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace("°", "");
        return normalized.equals("C") || normalized.equals("F") ? normalized : "";
    }

    private TemperatureSessionPresentation() {}
}
