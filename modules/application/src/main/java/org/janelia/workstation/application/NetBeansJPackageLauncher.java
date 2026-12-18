package org.janelia.workstation.application;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class NetBeansJPackageLauncher {

    private NetBeansJPackageLauncher() {
    }

    public static void main(String[] args) throws Exception {
        String brandingToken = System.getProperty("workstation.brandingToken", "janeliaws");
        String clusterName = System.getProperty("workstation.clusterName", "JaneliaWorkstation");

        Path payloadRoot = findPayloadRoot(brandingToken);
        Path platformRoot = payloadRoot.resolve("platform");
        URL[] bootClasspath = bootClasspath(platformRoot);

        String userdir = defaultUserdir(clusterName);
        System.setProperty("netbeans.home", platformRoot.toString());
        // nbexec turns --clusters/--userdir into these properties; org.netbeans.Main does not accept --clusters
        System.setProperty("netbeans.dirs", clusterPath(payloadRoot, brandingToken, clusterName));
        System.setProperty("netbeans.user", userdir);

        List<String> netbeansArgs = new ArrayList<>();
        netbeansArgs.add("--branding");
        netbeansArgs.add(brandingToken);
        netbeansArgs.add("--userdir");
        netbeansArgs.add(userdir);
        netbeansArgs.add("--laf");
        netbeansArgs.add("com.formdev.flatlaf.FlatDarkLaf");
        for (String arg : args) {
            netbeansArgs.add(arg);
        }

        // Do not close this loader: org.netbeans.Main.main() returns once startup is kicked off,
        // but the application keeps loading classes from these jars on other threads.
        URLClassLoader classLoader = new URLClassLoader(bootClasspath,
                NetBeansJPackageLauncher.class.getClassLoader());
        Thread.currentThread().setContextClassLoader(classLoader);
        Class<?> mainClass = Class.forName("org.netbeans.Main", true, classLoader);
        Method main = mainClass.getMethod("main", String[].class);
        main.invoke(null, (Object) netbeansArgs.toArray(new String[0]));
    }

    /**
     * The NetBeans bootstrap needs more than boot.jar (e.g. org-openide-util-lookup.jar provides
     * org.openide.util.LookupListener), which the native nbexec launcher normally puts on the
     * classpath. boot.jar must come first; the rest of platform/lib follows.
     */
    private static URL[] bootClasspath(Path platformRoot) throws Exception {
        Path lib = platformRoot.resolve("lib");
        List<URL> urls = new ArrayList<>();
        urls.add(lib.resolve("boot.jar").toUri().toURL());
        List<Path> otherJars = new ArrayList<>();
        try (var jars = Files.list(lib)) {
            jars.filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> !p.getFileName().toString().equals("boot.jar"))
                    .sorted()
                    .forEach(otherJars::add);
        }
        for (Path jar : otherJars) {
            urls.add(jar.toUri().toURL());
        }
        return urls.toArray(new URL[0]);
    }

    private static Path findPayloadRoot(String brandingToken) throws Exception {
        Path codeSource = Paths.get(NetBeansJPackageLauncher.class.getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        Path appDir = Files.isRegularFile(codeSource) ? codeSource.getParent() : codeSource;

        Path nestedPayload = appDir.resolve(brandingToken);
        if (Files.isDirectory(nestedPayload.resolve("platform"))) {
            return nestedPayload;
        }
        Path siblingPayload = appDir.getParent() == null ? null : appDir.getParent().resolve(brandingToken);
        if (siblingPayload != null && Files.isDirectory(siblingPayload.resolve("platform"))) {
            return siblingPayload;
        }
        if (Files.isDirectory(appDir.resolve("platform"))) {
            return appDir;
        }
        throw new IllegalStateException("Cannot locate NetBeans platform payload under " + appDir);
    }

    private static String clusterPath(Path payloadRoot, String brandingToken, String clusterName) throws Exception {
        Path clustersFile = payloadRoot.resolve("etc").resolve(brandingToken + ".clusters");
        List<String> clusterEntries = Files.exists(clustersFile)
                ? Files.readAllLines(clustersFile)
                : List.of("platform", "extra", clusterName);

        List<String> clusters = new ArrayList<>();
        for (String entry : clusterEntries) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty() || trimmed.equals("bin") || trimmed.equals("etc")) {
                continue;
            }
            Path cluster = payloadRoot.resolve(trimmed);
            if (Files.isDirectory(cluster)) {
                clusters.add(cluster.toString());
            }
        }
        return String.join(System.getProperty("path.separator"), clusters);
    }

    private static String defaultUserdir(String clusterName) {
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            return home + "/Library/Application Support/" + clusterName + "/0.4";
        }
        return home + "/." + clusterName + "/0.4";
    }
}
