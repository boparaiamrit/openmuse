package com.navree.openmuse.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * A conversation: UI items (what the user sees) and a compact model history
 * (user requests and final answers of earlier tasks; tool traffic of finished
 * tasks is dropped so follow-ups stay cheap). Stored as one JSON file each.
 */
public final class Conversation {
    public String id;
    public String title = "";
    public long created, updated;
    public String model = "";
    public boolean running;
    public int step;
    public JSONArray items = new JSONArray();
    public JSONArray history = new JSONArray();

    public static Conversation create() {
        Conversation c = new Conversation();
        c.id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        c.created = c.updated = System.currentTimeMillis();
        return c;
    }

    public synchronized int addItem(JSONObject item) {
        items.put(item);
        return items.length() - 1;
    }

    public synchronized JSONObject item(int i) {
        return J.obj(items, i);
    }

    public synchronized JSONObject toJson(boolean withHistory) {
        JSONObject o = J.o("id", id, "title", title, "created", created, "updated", updated,
                "model", model, "running", running, "step", step, "items", items);
        if (withHistory) J.put(o, "history", history);
        return o;
    }

    public static Conversation fromJson(JSONObject o) {
        if (o == null || o.optString("id").isEmpty()) return null;
        Conversation c = new Conversation();
        c.id = o.optString("id");
        c.title = o.optString("title");
        c.created = o.optLong("created");
        c.updated = o.optLong("updated");
        c.model = o.optString("model");
        c.running = o.optBoolean("running");
        c.step = o.optInt("step");
        JSONArray it = o.optJSONArray("items");
        if (it != null) c.items = it;
        JSONArray h = o.optJSONArray("history");
        if (h != null) c.history = h;
        return c;
    }

    /** Last user request and last answer, for the history list. */
    public synchronized String preview() {
        for (int i = items.length() - 1; i >= 0; i--) {
            JSONObject it = J.obj(items, i);
            String k = it.optString("k");
            if (k.equals("text") || k.equals("user")) {
                String t = it.optString("text").replace('\n', ' ').trim();
                return t.length() > 100 ? t.substring(0, 100) + "…" : t;
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ store

    /** One JSON file per conversation in a private directory. */
    public static final class Store {
        private final File dir;

        public Store(File dir) {
            this.dir = dir;
            dir.mkdirs();
        }

        private File file(String id) {
            return new File(dir, id.replaceAll("[^a-zA-Z0-9_-]", "") + ".json");
        }

        public synchronized Conversation load(String id) {
            if (id == null || id.isEmpty()) return null;
            File f = file(id);
            if (!f.exists()) return null;
            try (FileInputStream in = new FileInputStream(f)) {
                return fromJson(J.parse(MetaClient.readAll(in)));
            } catch (Exception e) {
                return null;
            }
        }

        /** Writes atomically (temp file + rename) so a crash never leaves half a file. */
        public synchronized void save(Conversation c) {
            File tmp = new File(dir, c.id + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(c.toJson(true).toString().getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            } catch (Exception e) {
                return;
            }
            File f = file(c.id);
            if (!tmp.renameTo(f)) {
                f.delete();
                tmp.renameTo(f);
            }
        }

        public synchronized void delete(String id) {
            file(id).delete();
        }

        /** Newest first: [{id, title, updated, preview}] */
        public synchronized JSONArray list() {
            List<Conversation> all = new ArrayList<>();
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) {
                if (!f.getName().endsWith(".json")) continue;
                Conversation c = load(f.getName().substring(0, f.getName().length() - 5));
                if (c != null) all.add(c);
            }
            Collections.sort(all, (a, b) -> Long.compare(b.updated, a.updated));
            JSONArray a = new JSONArray();
            for (Conversation c : all) a.put(J.o("id", c.id, "title", c.title, "updated", c.updated, "preview", c.preview(), "running", c.running));
            return a;
        }

        /** Marks tasks that were running when the app died as interrupted. Returns how many. */
        public synchronized int recoverInterrupted() {
            int n = 0;
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) {
                if (f.getName().endsWith(".tmp")) { f.delete(); continue; }
                if (!f.getName().endsWith(".json")) continue;
                Conversation c = load(f.getName().substring(0, f.getName().length() - 5));
                if (c == null || !c.running) continue;
                c.running = false;
                c.addItem(J.o("k", "error", "code", "interrupted",
                        "text", "This task was interrupted at step " + c.step + " (the app was closed or the phone stopped it). Send it again to retry."));
                save(c);
                n++;
            }
            return n;
        }
    }
}
