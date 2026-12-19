import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Loads an OEM Gson in the parent while the application still bundles its own version. */
public final class CompatibilityRunner {

    public static void main(String[] args) throws Exception {
        URL systemJar = Path.of(args[0]).toUri().toURL();
        String[] paths = args[1].split(Pattern.quote(System.getProperty("path.separator")));
        URL[] applicationUrls = new URL[paths.length];
        for (int i = 0; i < paths.length; i++) applicationUrls[i] = Path.of(paths[i]).toUri().toURL();
        try (URLClassLoader system = new URLClassLoader(new URL[]{systemJar}, ClassLoader.getPlatformClassLoader());
             URLClassLoader application = new URLClassLoader(applicationUrls, system)) {
            Class<?> parser = application.loadClass("com.google.gson.JsonParser");
            if (parser.getClassLoader() != system) throw new AssertionError("System Gson must take precedence");
            System.out.println("System JsonParser: " + parser.getProtectionDomain().getCodeSource().getLocation());
            Class<?>[] tests = new Class<?>[args.length - 2];
            for (int i = 0; i < tests.length; i++) tests[i] = application.loadClass(args[i + 2]);
            Class<?> core = application.loadClass("org.junit.runner.JUnitCore");
            Object result = core.getMethod("runClasses", Class[].class).invoke(null, (Object) tests);
            Class<?> type = result.getClass();
            System.out.println("Tests: " + type.getMethod("getRunCount").invoke(result));
            System.out.println("Failures: " + type.getMethod("getFailures").invoke(result));
            for (Object failure : (Iterable<?>) type.getMethod("getFailures").invoke(result)) {
                Throwable error = (Throwable) failure.getClass().getMethod("getException").invoke(failure);
                System.out.println("Failure type: " + error.getClass().getName());
            }
            if (!(boolean) type.getMethod("wasSuccessful").invoke(result)) System.exit(1);
        }
    }
}
