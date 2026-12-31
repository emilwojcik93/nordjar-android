package android.content;

/** Only what CarServer and Cars use. */
public class Context {
    public static final int MODE_PRIVATE = 0;
    private final java.util.Map<String, String> values = new java.util.HashMap<>();

    public String getString(int id) {
        return "Car";
    }

    public SharedPreferences getSharedPreferences(String name, int mode) {
        return new SharedPreferences() {
            public boolean contains(String key) {
                return values.containsKey(key);
            }

            public Editor edit() {
                return new Editor() {
                    public Editor putString(String key, String value) {
                        values.put(key, value);
                        return this;
                    }

                    public Editor remove(String key) {
                        values.remove(key);
                        return this;
                    }

                    public void apply() {
                    }
                };
            }
        };
    }
}
