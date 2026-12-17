package com.restartday.fitness.app;

import android.content.Context;
import com.restartday.fitness.R;
import com.restartday.fitness.domain.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** Offline providers have their own IDs and programming rules, independent of editorial approvals. */
final class TrainingCatalog {
    final Map<String, Exercise> entries = new LinkedHashMap<>();
    final Map<String, Integer> videos = new HashMap<>();
    final Map<String, String> english = new HashMap<>();
    final Map<String, String[]> original = new HashMap<>();
    final Set<String> automatic = new HashSet<>();
    final Set<String> pairs = new HashSet<>();

    static TrainingCatalog load(Context context) throws Exception {
        TrainingCatalog result = new TrainingCatalog();
        JSONArray rows = new JSONArray(ExerciseDatasetLoader.readUtf8(
                context.getResources().openRawResource(R.raw.training_catalog)));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String id = row.getString("id");
            String load = row.getString("load");
            String media = row.getString("media");
            resource(context, media);
            boolean timed = row.getBoolean("timed"), side = row.getBoolean("side");
            Exercise e = new Exercise.Builder(id, row.getString("name"))
                    .evidence(EvidenceStatus.DEFAULT_LIBRARY).source(id.startsWith("repdb_") ? "RepDB" : "Workout Free Videos")
                    .regions(list(row, "regions")).patterns(row.getString("pattern").split(" "))
                    .equipment(list(row, "equipment")).requiredEquipment(list(row, "requires"))
                    .primaryMuscles(list(row, "primary")).secondaryMuscles(list(row, "secondary"))
                    .stress("shoulder", stress(load.charAt(0))).stress("lower_back", stress(load.charAt(1)))
                    .stress("knee", stress(load.charAt(2))).difficulty(row.getString("difficulty"))
                    .instructions(list(row, "steps")).media("raw:" + media)
                    .prescriptions(dose(timed, side, 2, 20, "5-6"), dose(timed, side, 3, 30, "6-8"),
                            dose(timed, side, 4, 40, "7-8")).build();
            if (result.entries.put(id, e) != null) throw new IllegalArgumentException(id);
            if (row.getBoolean("auto")) result.automatic.add(id);
            if (row.has("video")) result.videos.put(id, resource(context, row.getString("video")));
            if (row.getInt("poses") == 2) result.pairs.add(id);
            result.english.put(id, row.getString("en"));
            result.original.put(id, list(row, "original"));
        }
        return result;
    }

    private static int resource(Context context, String name) {
        int id = context.getResources().getIdentifier(name, "raw", context.getPackageName());
        if (id == 0) throw new IllegalArgumentException(name);
        return id;
    }

    private static Prescription dose(boolean timed, boolean side, int sets, int seconds, String rpe) {
        return timed ? Prescription.hold(sets, seconds, rpe, 75, side)
                : new Prescription(sets, "8-12", rpe, 75).withPerSide(side);
    }

    private static String[] list(JSONObject row, String name) throws Exception {
        JSONArray values = row.getJSONArray(name);
        String[] result = new String[values.length()];
        for (int i = 0; i < result.length; i++) result[i] = values.getString(i);
        return result;
    }

    private static StressLevel stress(char c) {
        return c == 'H' ? StressLevel.HIGH : c == 'M' ? StressLevel.MEDIUM : StressLevel.LOW;
    }
}
