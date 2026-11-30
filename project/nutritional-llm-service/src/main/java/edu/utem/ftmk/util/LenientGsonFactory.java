package edu.utem.ftmk.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;

/**
 * LenientGsonFactory builds a Gson instance specifically for parsing raw
 * JSON text RETURNED BY AN LLM (as opposed to JSON we control ourselves,
 * e.g. our own Request/Response protocol messages).
 *
 * LLMs do not always follow the requested JSON schema perfectly - most
 * commonly, a numeric field (e.g. quantity_value) ends up containing a
 * descriptive phrase like "secukup rasa" (to taste) instead of a number.
 * Gson's default behaviour is to throw and abandon parsing the ENTIRE
 * response when this happens, discarding an otherwise good result.
 *
 * The Gson instance returned here falls back to 0 for any number field
 * that contains non-numeric text, instead of crashing - letting the rest
 * of the (likely still useful) response be saved.
 *
 * Shared by ExperimentRunner so every place that parses an LLM response
 * behaves the same way.
 */
public final class LenientGsonFactory {

    private LenientGsonFactory() {
        // utility class - not instantiable
    }

    public static Gson create() {
        return new GsonBuilder()
                .registerTypeAdapter(double.class, new LenientDoubleAdapter())
                .registerTypeAdapter(Double.class, new LenientDoubleAdapter())
                .registerTypeAdapter(int.class, new LenientIntAdapter())
                .registerTypeAdapter(Integer.class, new LenientIntAdapter())
                .create();
    }

    /** Lenient adapter for double/Double fields - see class javadoc above. */
    private static class LenientDoubleAdapter extends TypeAdapter<Double> {
        @Override
        public void write(JsonWriter out, Double value) throws IOException {
            out.value(value == null ? 0.0 : value);
        }

        @Override
        public Double read(JsonReader in) throws IOException {
            JsonToken token = in.peek();
            if (token == JsonToken.NULL) {
                in.nextNull();
                return 0.0;
            }
            if (token == JsonToken.STRING) {
                String text = in.nextString();
                try {
                    return Double.parseDouble(text.trim());
                } catch (NumberFormatException e) {
                    return 0.0; // e.g. "secukup rasa" instead of a number
                }
            }
            return in.nextDouble();
        }
    }

    /** Lenient adapter for int/Integer fields (e.g. servings_estimated). */
    private static class LenientIntAdapter extends TypeAdapter<Integer> {
        @Override
        public void write(JsonWriter out, Integer value) throws IOException {
            out.value(value == null ? 0 : value);
        }

        @Override
        public Integer read(JsonReader in) throws IOException {
            JsonToken token = in.peek();
            if (token == JsonToken.NULL) {
                in.nextNull();
                return 0;
            }
            if (token == JsonToken.STRING) {
                String text = in.nextString();
                try {
                    return (int) Double.parseDouble(text.trim());
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
            return in.nextInt();
        }
    }
}