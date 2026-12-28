package com.mikael.nexusofflineai;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Persistent checkpoints for resumable, bounded AI-agent tasks. */
final class AgentTaskStore {
    private static final String PREFS = "nexus_agent_tasks";
    private static final String KEY_TASKS = "tasks";
    static final String WORK_PREFIX = "nexus-agent-";

    private AgentTaskStore() { }

    static synchronized void save(Context context, Task task) {
        JSONArray all = readArray(context);
        JSONArray next = new JSONArray();
        boolean replaced = false;
        for (int i = 0; i < all.length(); i++) {
            JSONObject item = all.optJSONObject(i);
            if (item == null) continue;
            if (task.id.equals(item.optString("id"))) {
                next.put(toJson(task));
                replaced = true;
            } else {
                next.put(item);
            }
        }
        if (!replaced) next.put(toJson(task));
        prefs(context).edit().putString(KEY_TASKS, next.toString()).apply();
    }

    static synchronized Task get(Context context, String id) {
        JSONArray all = readArray(context);
        for (int i = 0; i < all.length(); i++) {
            JSONObject item = all.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) return fromJson(item);
        }
        return null;
    }

    static synchronized List<Task> list(Context context) {
        ArrayList<Task> tasks = new ArrayList<>();
        JSONArray all = readArray(context);
        for (int i = 0; i < all.length(); i++) {
            JSONObject item = all.optJSONObject(i);
            if (item != null) tasks.add(fromJson(item));
        }
        return tasks;
    }

    static void enqueue(Context context, Task task, long delayMinutes, boolean replace) {
        Constraints.Builder constraints = new Constraints.Builder();
        if (task.requiresNetwork) {
            constraints.setRequiredNetworkType(NetworkType.CONNECTED);
        }
        Data input = new Data.Builder().putString(AgentTaskWorker.KEY_TASK_ID, task.id).build();
        OneTimeWorkRequest.Builder requestBuilder =
                new OneTimeWorkRequest.Builder(AgentTaskWorker.class)
                        .setInputData(input)
                        .setInitialDelay(Math.max(0, delayMinutes), TimeUnit.MINUTES)
                        .addTag(WORK_PREFIX + task.id);
        if (task.requiresNetwork) {
            requestBuilder.setConstraints(constraints.build());
        }
        OneTimeWorkRequest request = requestBuilder.build();

        WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_PREFIX + task.id,
                replace ? ExistingWorkPolicy.REPLACE : ExistingWorkPolicy.APPEND_OR_REPLACE,
                request);
    }

    static void cancel(Context context, String taskId) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_PREFIX + taskId);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONArray readArray(Context context) {
        try {
            return new JSONArray(prefs(context).getString(KEY_TASKS, "[]"));
        } catch (JSONException error) {
            return new JSONArray();
        }
    }

    private static JSONObject toJson(Task task) {
        JSONObject item = new JSONObject();
        try {
            item.put("id", task.id);
            item.put("title", task.title);
            item.put("objective", task.objective);
            item.put("providerId", task.providerId);
            item.put("modelUri", task.modelUri);
            item.put("requiresNetwork", task.requiresNetwork);
            item.put("createdAt", task.createdAt);
            item.put("deadlineAt", task.deadlineAt);
            item.put("intervalMinutes", task.intervalMinutes);
            item.put("maxSteps", task.maxSteps);
            item.put("steps", task.steps);
            item.put("status", task.status);
            item.put("currentQuery", task.currentQuery);
            item.put("progressLog", task.progressLog);
            item.put("finalReport", task.finalReport);
            item.put("pendingGithubAction", task.pendingGithubAction);
            item.put("lastGithubResult", task.lastGithubResult);
            item.put("lastBrowserResult", task.lastBrowserResult);
            item.put("geminiInteractionId", task.geminiInteractionId);
            item.put("geminiProviderId", task.geminiProviderId);
            item.put("geminiModel", task.geminiModel);
        } catch (JSONException ignored) { }
        return item;
    }

    private static Task fromJson(JSONObject item) {
        Task task = new Task();
        task.id = item.optString("id", "");
        task.title = item.optString("title", "Tarefa");
        task.objective = item.optString("objective", "");
        task.providerId = item.optString("providerId", "");
        task.modelUri = item.optString("modelUri", "");
        task.requiresNetwork = item.optBoolean("requiresNetwork",
                !"local".equals(task.providerId));
        task.createdAt = item.optLong("createdAt", System.currentTimeMillis());
        task.deadlineAt = item.optLong("deadlineAt", task.createdAt);
        task.intervalMinutes = item.optInt("intervalMinutes", 15);
        task.maxSteps = item.optInt("maxSteps", 20);
        task.steps = item.optInt("steps", 0);
        task.status = item.optString("status", "QUEUED");
        task.currentQuery = item.optString("currentQuery", task.objective);
        task.progressLog = item.optString("progressLog", "");
        task.finalReport = item.optString("finalReport", "");
        task.pendingGithubAction = item.optString("pendingGithubAction", "");
        task.lastGithubResult = item.optString("lastGithubResult", "");
        task.lastBrowserResult = item.optString("lastBrowserResult", "");
        task.geminiInteractionId = item.optString("geminiInteractionId", "");
        task.geminiProviderId = item.optString("geminiProviderId", "");
        task.geminiModel = item.optString("geminiModel", "");
        return task;
    }

    static final class Task {
        String id = UUID.randomUUID().toString();
        String title = "Nova tarefa de agente";
        String objective = "";
        String providerId = "";
        String modelUri = "";
        boolean requiresNetwork = true;
        long createdAt = System.currentTimeMillis();
        long deadlineAt = createdAt + TimeUnit.HOURS.toMillis(24);
        int intervalMinutes = 15;
        int maxSteps = 20;
        int steps = 0;
        String status = "QUEUED";
        String currentQuery = "";
        String progressLog = "";
        String finalReport = "";
        String pendingGithubAction = "";
        String lastGithubResult = "";
        String lastBrowserResult = "";
        String geminiInteractionId = "";
        String geminiProviderId = "";
        String geminiModel = "";

        void log(String line) {
            String clean = line == null ? "" : line.trim();
            if (clean.isEmpty()) return;
            String next = progressLog + (progressLog.isEmpty() ? "" : "\n")
                    + "[" + (steps + 1) + "] " + clean;
            if (next.length() > 12000) next = next.substring(next.length() - 12000);
            progressLog = next;
        }
    }
}
