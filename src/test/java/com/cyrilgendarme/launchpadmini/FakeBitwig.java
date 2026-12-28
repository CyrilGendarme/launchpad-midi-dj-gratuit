package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;

/**
 * A stand-in for Bitwig: every API object is a node found by its path. Values are set by the tests, calls
 * are logged, and clips really hold notes. Only what the extension relies on is modelled.
 */
class FakeBitwig {
    record Note(double velocity, double duration, boolean muted) {}

    final Map<String, Object> values = new HashMap<>();
    final Map<String, Object> observers = new HashMap<>();
    final List<String> calls = new ArrayList<>();
    final List<String> sysex = new ArrayList<>();
    final PriorityQueue<Task> tasks = new PriorityQueue<>(Comparator.comparingLong((Task t) -> t.at).thenComparingLong(t -> t.order));
    /** Notes of a clip by [step, key], for each clip cursor path. */
    final Map<String, TreeMap<List<Integer>, Note>> clips = new HashMap<>();
    /** Called with each logged call, to react as Bitwig would. */
    java.util.function.Consumer<String> reaction = call -> {};
    /** Path of the device search by "track/device id". */
    final Map<String, String> matched = new HashMap<>();
    long now, order;
    Object midi;

    record Task(long at, long order, Runnable run) {}

    final ControllerHost host = node("host", ControllerHost.class);

    void set(String path, Object value) { values.put(path, value); }

    void run(long millis) {
        long end = now + millis;
        while (!tasks.isEmpty() && tasks.peek().at <= end) {
            Task task = tasks.poll();
            now = task.at;
            task.run.run();
        }
        now = end;
    }

    @SuppressWarnings("unchecked")
    <T> T node(String path, Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new Node(path));
    }

    private class Node implements InvocationHandler {
        private final String path;
        Node(String path) { this.path = path; }

        @Override
        public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
            Object[] args = arguments == null ? new Object[0] : arguments;
            String name = method.getName();
            if (name.equals("toString")) return path;
            if (name.equals("hashCode")) return path.hashCode();
            if (name.equals("equals")) return proxy == args[0];
            if (path.endsWith("CLIP")) {
                Object result = clip(name, args);
                if (result != null) return result == Void.TYPE ? null : result;
            }
            switch (name) {
                case "scheduleTask" -> { tasks.add(new Task(now + (Long) args[1], order++, (Runnable) args[0])); return null; }
                case "sendSysex" -> { sysex.add((String) args[0]); return null; }
                case "setMidiCallback" -> { midi = args[0]; return null; }
                case "markInterested", "requestFlush" -> { return null; }
                case "get", "getRaw", "red", "green", "blue" -> { return value(path + (name.equals("get") ? "" : "." + name), method, proxy); }
                case "set", "setImmediately", "setRaw" -> {
                    values.put(path + (name.equals("setRaw") ? ".getRaw" : ""), args[0]);
                    log(path + "." + name + "(" + args[0] + ")");
                    return null;
                }
                case "setDeviceMatcher" -> {
                    matched.put(path.substring(0, path.lastIndexOf(".devices")) + "/" + args[0].toString().replaceAll(".*matcher:", ""), path);
                    return null;
                }
                default -> { }
            }
            if (name.startsWith("add") && name.endsWith("Observer")) { observers.put(path + "." + name, args[0]); return null; }
            if (method.getReturnType() == void.class) { log(path + "." + name + Arrays.toString(args)); return null; }
            // Children: banks and named cursors are told apart by their arguments
            String child = switch (name) {
                case "getItemAt" -> path + "[" + args[0] + "]";
                case "createCursorTrack", "createLauncherCursorClip" -> args.length > 2 ? path + "." + args[0] : path + "." + name;
                case "createTrackBank" -> path + ".bank" + args[0];
                case "createBitwigDeviceMatcher" -> path + ".matcher:" + args[0];
                case "createDeviceBank" -> path + ".devices" + order++;
                case "createParameter" -> path + "." + args[0];
                default -> path + "." + name;
            };
            // Bitwig ignores an id it does not know: the ids seen on the real device have no prefix
            if (name.equals("createParameter")) require(!((String) args[0]).contains("/"), "unknown parameter " + args[0]);
            Class<?> type = method.getReturnType();
            // bitwig.jar has lost its generics: give items every interface the extension casts them to
            if (name.equals("getItemAt")) type = item(path);
            if (!type.isInterface()) throw new IllegalStateException("No fake for " + path + "." + name);
            Class<?>[] types = name.equals("getStringSetting") ? new Class<?>[] {type, Setting.class} : new Class<?>[] {type};
            return Proxy.newProxyInstance(type.getClassLoader(), types, new Node(child));
        }

        private Class<?> item(String bank) {
            if (bank.contains(".devices")) return Device.class;
            if (bank.endsWith("lipLauncherSlotBank")) return ClipLauncherSlot.class;
            if (bank.endsWith("sceneBank")) return Scene.class;
            if (bank.endsWith("createDrumPadBank")) return DrumPad.class;
            return Track.class;
        }

        private Object clip(String name, Object[] a) {
            TreeMap<List<Integer>, Note> notes = clips.computeIfAbsent(path, p -> new TreeMap<>(Comparator.comparing((List<Integer> l) -> l.get(0)).thenComparing(l -> l.get(1))));
            switch (name) {
                case "getStep" -> { return step(notes, List.of((Integer) a[1], (Integer) a[2])); }
                case "setStep" -> {
                    // As in Bitwig, a new note cuts the one it lands on
                    int x = (Integer) a[1], key = (Integer) a[2];
                    require(!notes.containsKey(List.of(x, key)), "note written over another at " + x);
                    notes.put(List.of(x, key), new Note((Integer) a[3] / 127.0, (Double) a[4], false));
                }
                case "clearStep" -> notes.remove(List.of((Integer) a[1], (Integer) a[2]));
                case "moveStep" -> {
                    int x = (Integer) a[1], key = (Integer) a[2], to = x + (Integer) a[3];
                    Note note = notes.remove(List.of(x, key));
                    require(note != null, "no note to move at " + x);
                    require(!notes.containsKey(List.of(to, key)), "note moved over another at " + to);
                    notes.put(List.of(to, key), note);
                }
                default -> { return null; }
            }
            log(path + "." + name + Arrays.toString(a));
            return Void.TYPE;
        }

        private Object step(TreeMap<List<Integer>, Note> notes, List<Integer> at) {
            return Proxy.newProxyInstance(NoteStep.class.getClassLoader(), new Class<?>[] {NoteStep.class}, (p, method, args) -> {
                Note note = notes.get(at);
                return switch (method.getName()) {
                    case "state" -> method.getReturnType().getEnumConstants()[note == null ? empty(method) : on(method)];
                    case "velocity" -> note.velocity();
                    case "duration" -> note.duration();
                    case "isMuted" -> note != null && note.muted();
                    case "setIsMuted" -> { notes.put(at, new Note(note.velocity(), note.duration(), (Boolean) args[0])); yield null; }
                    default -> throw new IllegalStateException(method.getName());
                };
            });
        }
    }

    private static int on(Method m) { return named(m, "NoteOn"); }
    private static int empty(Method m) { return named(m, "Empty"); }
    private static int named(Method m, String name) {
        Object[] all = m.getReturnType().getEnumConstants();
        for (int i = 0; i < all.length; i++) if (all[i].toString().equals(name)) return i;
        throw new IllegalStateException(name + " not in " + Arrays.toString(all));
    }

    private void log(String call) {
        calls.add(call);
        reaction.accept(call);
    }

    private Object value(String path, Method method, Object proxy) {
        Object value = values.get(path);
        if (value != null) {
            if (method.getReturnType() == float.class) return ((Number) value).floatValue();
            return value;
        }
        if (method.getReturnType() == boolean.class) return false;
        if (method.getReturnType() == int.class) return 0;
        if (method.getReturnType() == double.class) return 0.0;
        if (method.getReturnType() == float.class) return 0.5f;
        return proxy instanceof StringValue || proxy instanceof EnumValue ? "" : null;
    }

    static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
