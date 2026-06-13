/*
 * Author: Blake McBride
 * Date: 2/16/20
 *
 * I've found that I sometimes spend more time messing with build programs (such 
 * as Maven, Gradle, and others) than the underlying application I am trying to 
 * build.  They all do the normal things very, very easily.  But when you try to
 * go off their beaten path it gets real difficult real fast.  Being sick and
 * tired of this, and having easily built a shell script to build what I want, I
 * needed a more portable solution.  The files in this directory are that solution.
 *
 * It should be noted, however, that unlike a shell script, this build system 
 * does not execute commands that are already done.  In other words, only the 
 * minimum steps necessary to rebuild a system are actually executed.  So, this 
 * build system runs as fast as the others.
 *
 * There are two classes as follows:
 *
 *     BuildUtils -  the generic utilities needed to build
 *     Tasks      -  the application-specific build procedures (or tasks)
 *
 *    Non-private instance methods with no parameters are considered tasks.
 */

import org.kissweb.BuildUtils;

import static org.kissweb.BuildUtils.*;

/**
 * This class contains the tasks that are executed by the build system.
 * <br><br>
 * The build system finds the names of the tasks through reflection.
 * It also does camelCase conversion.  So a task named abcDef may be evoked
 * as abc-def.
 * <br><br>
 * Each task must be declared as a public static method with no parameters.
 */
public class Tasks {

    final static String LIBS = "libs";  // compile time location

    /**
     * Single source of truth for all shared dependency versions, loaded once
     * at class-load time from {@code dependencies.properties} at the project
     * root.  Gradle reads the same file via {@code ext}; Maven mirrors it in
     * its {@code <properties>} block (Maven cannot read an external file for
     * {@code <dependency>} versions).  The {@link #checkDeps()} task verifies
     * all three build tools stay in lockstep.
     */
    private static final java.util.Properties DEPS = loadDeps();

    // Things that change semi-often -- now sourced from dependencies.properties
    final static String groovyVer = dep("groovy.version");
    final static String postgresqlVer = dep("postgresql.version");
    final static String tomcatVer = dep("tomcat.version");
    final static ForeignDependencies foreignLibs = buildForeignDependencies();
    final static LocalDependencies localLibs = buildLocalDependencies();
    final static String tomcatTarFile = "apache-tomcat-" + tomcatVer + ".tar.gz";
    final static String BUILDDIR = "work";
    final static String explodedDir = BUILDDIR + "/" + "exploded";
    final static String postgresqlJar = "postgresql-" + postgresqlVer + ".jar";
    final static String groovyJar = "groovy-" + groovyVer + ".jar";
    /**
     * Network ports the embedded Tomcat and the front-end dev server bind
     * to. All four default to Kiss's traditional values; each can be
     * overridden on the bld command line so multiple Kiss instances can
     * run side by side without colliding.
     * <ul>
     *   <li><code>-dp PORT</code> / <code>--debug-port=PORT</code>  — JDWP debug (default 9000)</li>
     *   <li><code>-bp PORT</code> / <code>--backend-port=PORT</code>   — Tomcat HTTP (default 8080)</li>
     *   <li><code>-sp PORT</code> / <code>--shutdown-port=PORT</code> — Tomcat shutdown signal (default 8005)</li>
     *   <li><code>-fp PORT</code> / <code>--frontend-port=PORT</code> — develop()'s static-file server (default 8000)</li>
     * </ul>
     * The HTTP and shutdown ports are written into
     * <code>tomcat/conf/server.xml</code> on every {@link #setupTomcat()};
     * the debug port into <code>tomcat/bin/debug</code>; the front-end
     * port into the SimpleWebServer command line. All four are re-applied
     * on every <code>bld</code> invocation, so you can pick different
     * values for each run with no manual cleanup.
     */
    static String debugPort    = "9000";
    static String backendPort  = "8080";
    static String shutdownPort = "8005";
    static String frontendPort = "8000";

    /**
     * Main entry point for the build system.  It tells the build system what arguments were passed in
     * and what class contains all the tasks.
     *
     * @param args the arguments to the program
     * @throws Exception if exception is thrown
     * @throws InstantiationException if the class cannot be instantiated
     */
    public static void main(String[] args) throws Exception {
        args = consumePortOptions(args);
        BuildUtils.build(args, Tasks.class, LIBS);
    }

    /**
     * Pull port-override options out of <code>args</code> if present, set
     * the corresponding static fields, and return the remaining arguments
     * for normal task dispatch. Recognized flags (any position):
     * <pre>
     *   -dp PORT, --debug-port=PORT      JDWP   (default 9000)
     *   -bp PORT, --backend-port=PORT    HTTP   (default 8080)
     *   -sp PORT, --shutdown-port=PORT   Tomcat shutdown signal (default 8005)
     *   -fp PORT, --frontend-port=PORT   develop()'s static server (default 8000)
     * </pre>
     * Non-numeric or out-of-range values are reported on stderr; the
     * default is kept in that case.
     */
    private static String[] consumePortOptions(String[] args) {
        java.util.List<String> out = new java.util.ArrayList<>(args.length);
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            String[] pair = matchPortOption(a);
            if (pair != null && pair[1] != null) {
                setPort(pair[0], pair[1]);
            } else if (pair != null) {
                if (i + 1 < args.length) {
                    setPort(pair[0], args[i + 1]);
                    i++;
                } else {
                    System.err.println("missing value for " + a + "; ignoring");
                }
            } else {
                out.add(a);
            }
        }
        return out.toArray(new String[0]);
    }

    /**
     * Match one arg against the port-option flags. Returns a 2-element
     * array <code>{which, value}</code> on match, or <code>null</code>
     * otherwise. <code>which</code> is one of "debug", "http", "shutdown",
     * "frontend". <code>value</code> is the part after "=" for long-form
     * options that include one, or <code>null</code> when the value is
     * the next argument.
     */
    private static String[] matchPortOption(String a) {
        if (a.equals("-dp") || a.equals("--debug-port"))     return new String[]{"debug",    null};
        if (a.equals("-bp") || a.equals("--backend-port"))   return new String[]{"http",     null};
        if (a.equals("-sp") || a.equals("--shutdown-port"))  return new String[]{"shutdown", null};
        if (a.equals("-fp") || a.equals("--frontend-port"))  return new String[]{"frontend", null};
        if (a.startsWith("--debug-port="))    return new String[]{"debug",    a.substring("--debug-port=".length())};
        if (a.startsWith("--backend-port="))  return new String[]{"http",     a.substring("--backend-port=".length())};
        if (a.startsWith("--shutdown-port=")) return new String[]{"shutdown", a.substring("--shutdown-port=".length())};
        if (a.startsWith("--frontend-port=")) return new String[]{"frontend", a.substring("--frontend-port=".length())};
        return null;
    }

    private static void setPort(String which, String value) {
        int p;
        try {
            p = Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            System.err.println(which + " port '" + value + "' is not a number; using default");
            return;
        }
        if (p <= 0 || p >= 65536) {
            System.err.println(which + " port '" + value + "' is out of range; using default");
            return;
        }
        String s = Integer.toString(p);
        switch (which) {
            case "debug":    debugPort    = s; break;
            case "http":     backendPort  = s; break;
            case "shutdown": shutdownPort = s; break;
            case "frontend": frontendPort = s; break;
        }
    }

    /**
     * Display a list of valid tasks.  It is called by the build system
     * when the user selects the 'list-tasks' task.
     * <br><br>
     * The build system expects this method to be named listTasks.
     *
     * @see BuildUtils#build
     */
    public static void listTasks() {
        println("");
        println("develop                  build and run the entire system in the foreground");
        println("start-backend            build and run backend in the background");
        println("start-frontend           build and run frontend in the background");
        println("stop-backend             stop the background backend");
        println("stop-frontend            stop the background frontend");
        println("build                    build the entire system but don't run it");
        println("war                      create deployable war file");

        println("");
        println("clean                    remove all compiled files");
        println("realclean                + remove downloaded jar files and tomcat");
        println("ideclean                 + IDE files");
        println("");

        println("jar                      build Kiss.jar");
        println("javadoc                  build javadoc files");
        println("kisscmd                  build a command-line executable jar file");
        println("KissGP                   + include Groovy, and the PostgreSQL driver");
        println("");

        println("libs                     download foreign jar files");
        println("setup-tomcat             set up tomcat");
        println("unit-tests               build the system for unit testing (KissUnitTest.jar)");
        println("check-deps               verify dependency versions agree across Maven/Gradle/bld");
        println("");
        println("Options (any position):");
        println("  -dp PORT, --debug-port=PORT       JDWP debug port (default 9000)");
        println("  -bp PORT, --backend-port=PORT     development back-end port (default 8080)");
        println("  -sp PORT, --shutdown-port=PORT    Tomcat shutdown port (default 8005)");
        println("  -fp PORT, --frontend-port=PORT    development front-end port (default 8000)");
        println("");
    }

    /**
     * Build the whole system
     * <br><br>
     * 1. download needed jar files<br>
     * 2. build the system into a deployable war file<br>
     * 3. set up a local tomcat server<br>
     * 4. deploy the war file to the local tomcat<br>
     * 5. build JavaDocs
     */
    public static void build() {
        war();
        setupTomcat();
        deployWar();
        javadoc();
    }

    /**
     * This creates a command-line executable jar file that runs the org.kissweb.Main class.
     * You can put your custom code in the org.kissweb.Main class and build the runnable jar.
     * For a possible better solution, see the KissGP target.
     */
    public static void kisscmd() {
        final String targetPath = BUILDDIR + "/cmdline";
        final String manifest = targetPath + "/META-INF/MANIFEST.MF";
        final String jarFile = BUILDDIR + "/kisscmd.jar";
        libs();

        unJarAllLibs(targetPath, localLibs, foreignLibs);
        buildJava("src/main/core", targetPath, localLibs, foreignLibs, null);
        rmTree(targetPath + "/META-INF");
        createManifest(manifest, "org.kissweb.Main");
        createJar(targetPath, jarFile);
    }

    /**
     * Download needed foreign libraries
     */
    public static void libs() {
        checkDeps();
        downloadAll(foreignLibs);
    }

    /**
     * Create Kiss.jar.  This is a JAR file that can be used in other apps as a
     * utility library.
     */
    private static void jar(boolean unitTest) {
        libs();
        buildJava("src/main/core", explodedDir + "/WEB-INF/classes", localLibs, foreignLibs, null);
        if (unitTest)
            buildJava("src/test/core", explodedDir + "/WEB-INF/classes", localLibs, foreignLibs, explodedDir + "/WEB-INF/classes");
        rm(explodedDir + "/WEB-INF/lib/jakarta.servlet-api-4.0.1.jar");
        createJar(explodedDir + "/WEB-INF/classes", BUILDDIR + "/Kiss.jar");
        //println("Kiss.jar has been created in the " + BUILDDIR + " directory");
    }

    /**
     * Build Kiss.jar<br><br>
     * This is a JAR file that can be used in other apps as a utility library.
     */
    public static void jar() {
        jar(false);
    }

    /**
     * Create an executable JAR that includes Kiss, Groovy, and the PostgreSQL driver.
     * It runs an arbitrary groovy file in the context of Kiss and PostgreSQL.
     * <br><br>
     * All that is needed is KissGP.jar
     * <br><br>
     * Usage:  java -jar KissGP.jar [groovy-file] [args]...
     * <br><br>
     * Other databases can be used also.  See the manual.
     */
    public static void KissGP() {
        final String name = "KissGP";
        final String workDir = BUILDDIR + "/" + name;
        final String jarName = workDir + ".jar";
        jar(false);
        rmTree(workDir);
        rm(jarName);
        unJar(workDir, BUILDDIR + "/Kiss.jar");
        unJar(workDir, "libs/" + postgresqlJar);
        rm(workDir + "/META-INF/MANIFEST.MF");
        unJar(workDir, "libs/" + groovyJar);
        createJar(workDir, jarName);
        rmTree(workDir);
    }

    /**
     * Build the system for unit testing. (KissUnitTest.jar)
     */
    public static void unitTests() {
        final String name = "KissUnitTest";
        final String workDir = BUILDDIR + "/" + name;
        final String jarName = workDir + ".jar";
        jar(true);
        rmTree(workDir);
        rm(jarName);
        unJar(workDir, BUILDDIR + "/Kiss.jar");
        unJar(workDir, "libs/" + postgresqlJar);

        // jUnit stuff
        final String jupiter = dep("junit-jupiter.version");
        final String platform = dep("junit-platform.version");
        unJar(workDir, "libs/junit-jupiter-engine-" + jupiter + ".jar");
        unJar(workDir, "libs/junit-jupiter-api-" + jupiter + ".jar");
        unJar(workDir, "libs/junit-jupiter-params-" + jupiter + ".jar");
        unJar(workDir, "libs/junit-platform-console-" + platform + ".jar");
        unJar(workDir, "libs/junit-platform-console-standalone-" + platform + ".jar");

        unJar(workDir, "libs/" + groovyJar);
        rm(workDir + "/META-INF/MANIFEST.MF");
        writeToFile(workDir + "/META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMain-Class: org.junit.platform.console.ConsoleLauncher\nClass-Path: KissUnitTest.jar\n");
        createJar(workDir, jarName);
        rmTree(workDir);
    }

    /**
     * Build the system into explodedDir
     */
    public static void buildSystem() {
        libs();
        copyTree("src/main/frontend", explodedDir);
        writeToFile(explodedDir + "/META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n");
        // Exclude oauth.db (and SQLite's transactional sidecar files) ---
        // these are the runtime persistence files for the OAuth
        // authorization server.  They only exist in the deployed
        // location; clobbering them from source would lose all registered
        // clients, refresh tokens, and signing keys.  The legacy oauth.ini
        // is excluded for the same reason (any leftover file from a
        // pre-SQLite deployment).
        copyTreeRegex("src/main/backend", explodedDir + "/WEB-INF/backend", null,
                "oauth\\.(db|ini)(-(journal|wal|shm))?");
        copyTree(LIBS, explodedDir + "/WEB-INF/lib");
        buildJava("src/main/core", explodedDir + "/WEB-INF/classes", localLibs, foreignLibs, null);
        buildJava("src/test/core", explodedDir + "/WEB-INF/test-classes", localLibs, foreignLibs, explodedDir + "/WEB-INF/classes");
        buildJava("src/main/precompiled", explodedDir + "/WEB-INF/classes", localLibs, foreignLibs, explodedDir + "/WEB-INF/classes");
        rm(explodedDir + "/WEB-INF/lib/jakarta.servlet-api-4.0.1.jar");
        copyRegex("src/main/core/org/kissweb/lisp", explodedDir + "/WEB-INF/classes/org/kissweb/lisp", ".*\\.lisp", null, false);
        copy("src/main/core/log4j2.xml", explodedDir + "/WEB-INF/classes");
        copyForce("src/main/core/WEB-INF/web-unsafe.xml", explodedDir + "/WEB-INF/web.xml");
    }

    /**
     * Build the system and create the deployable WAR file.
     */
    public static void war() {
        buildSystem();
        copyForce("src/main/core/WEB-INF/web-secure.xml", explodedDir + "/WEB-INF/web.xml");
        createJar(explodedDir, BUILDDIR + "/Kiss.war");
        copyForce("src/main/core/WEB-INF/web-unsafe.xml", explodedDir + "/WEB-INF/web.xml");
        //println("Kiss.war has been created in the " + BUILDDIR + " directory");
    }

    private static void deployWar() {
        copy(BUILDDIR + "/Kiss.war", "tomcat/webapps/ROOT.war");
    }

    /**
     * Unpack and install tomcat
     */
    public static void setupTomcat() {
        if (!exists("tomcat/bin/startup.sh")) {
            download(tomcatTarFile, ".", "https://archive.apache.org/dist/tomcat/tomcat-11/v" + tomcatVer + "/bin/apache-tomcat-" + tomcatVer + ".tar.gz");
            gunzip(tomcatTarFile, "tomcat", 1);
            rmTree("tomcat/webapps/ROOT");
            //run("tar xf apache-tomcat-9.0.31.tar.gz --one-top-level=tomcat --strip-components=1");
        }
        // Always re-stamp server.xml with the current backendPort / shutdownPort
        // so the options take effect on each bld invocation.
        rewriteServerXmlPorts();
        if (isWindows) {
            System.err.println("Setting up tomcat.  Please wait...");
            rm("tomcat\\conf\\tomcat-users.xml");
            // The following is needed by NetBeans
            writeToFile("tomcat\\conf\\tomcat-users.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                    "<tomcat-users xmlns=\"http://tomcat.apache.org/xml\"\n" +
                    "              xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n" +
                    "              xsi:schemaLocation=\"http://tomcat.apache.org/xml tomcat-users.xsd\"\n" +
                    "              version=\"1.0\">\n" +
                    "  <user username=\"admin\" password=\"admin\" roles=\"tomcat,manager-script\" />\n" +
                    "</tomcat-users>\n");
            // writeToFile is a no-op when the target exists, so explicitly
            // remove the helper scripts first.  Without this, changes to
            // debugPort (KISS_DEBUG_PORT) or to the current working directory
            // would not propagate into the regenerated scripts.
            rm("tomcat\\bin\\debug.cmd");
            rm("tomcat\\bin\\stopdebug.cmd");
            writeToFile("tomcat\\bin\\debug.cmd", "@echo off\n" +
                    "cd " + getcwd() + "\\tomcat\\bin\n" +
                    "set JAVA_HOME=" + getJavaPathOnWindows() + "\n" +
                    "set CATALINA_HOME=" + getTomcatPath() + "\n" +
                    "set JPDA_ADDRESS=" + debugPort + "\n" +
                    "set JPDA_TRANSPORT=dt_socket\n" +
                    "catalina.bat jpda start\n");
            writeToFile("tomcat\\bin\\stopdebug.cmd", "@echo off\n" +
                    "cd " + getcwd() + "\\tomcat\\bin\n" +
                    "set JAVA_HOME=" + getJavaPathOnWindows() + "\n" +
                    "set CATALINA_HOME=" + getTomcatPath() + "\n" +
                    "shutdown.bat\n");
        } else {
            rm("tomcat/conf/tomcat-users.xml");
            // The following is needed by NetBeans
            writeToFile("tomcat/conf/tomcat-users.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                    "<tomcat-users xmlns=\"http://tomcat.apache.org/xml\"\n" +
                    "              xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n" +
                    "              xsi:schemaLocation=\"http://tomcat.apache.org/xml tomcat-users.xsd\"\n" +
                    "              version=\"1.0\">\n" +
                    "  <user username=\"admin\" password=\"admin\" roles=\"tomcat,manager-script\" />\n" +
                    "</tomcat-users>\n");
            // writeToFile is a no-op when the target exists, so explicitly
            // remove the debug helper first.  Without this, changes to
            // debugPort (KISS_DEBUG_PORT) or to the current working directory
            // would not propagate into the regenerated script.
            rm("tomcat/bin/debug");
            writeToFile("tomcat/bin/debug", "#\n" +
                    "cd " + getcwd() + "/tomcat/bin\n" +
                    "export JPDA_ADDRESS=" + debugPort + "\n" +
                    "export JPDA_TRANSPORT=dt_socket\n" +
                    "./catalina.sh jpda start\n");
            makeExecutable("tomcat/bin/debug");
        }
        /* The SQLite jar file doesn't correctly support this.
        if (isSunOS) {
            writeToFile("tomcat/bin/setenv.sh","export JAVA_OPTS=\"-Dorg.sqlite.lib.path=/usr/lib/amd64 -Dorg.sqlite.lib.name=libsqlite3.so\"\n");
        }
         */
    }

    /**
     * Edit <code>tomcat/conf/server.xml</code> in place so the
     * <code>&lt;Server&gt;</code> shutdown port and the HTTP/1.1
     * <code>&lt;Connector&gt;</code> port match the currently configured
     * values. Idempotent — repeated calls converge on the configured
     * ports, regardless of what was in the file previously.
     */
    private static void rewriteServerXmlPorts() {
        java.nio.file.Path p = java.nio.file.Paths.get("tomcat/conf/server.xml");
        if (!java.nio.file.Files.exists(p))
            return;   // tomcat not yet installed; setupTomcat runs again later
        try {
            String content = new String(java.nio.file.Files.readAllBytes(p), java.nio.charset.StandardCharsets.UTF_8);
            String updated = content
                    .replaceFirst("<Server port=\"\\d+\"",
                                  "<Server port=\"" + shutdownPort + "\"")
                    .replaceFirst("<Connector port=\"\\d+\" protocol=\"HTTP/1\\.1\"",
                                  "<Connector port=\"" + backendPort + "\" protocol=\"HTTP/1.1\"");
            if (!updated.equals(content))
                java.nio.file.Files.write(p, updated.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            System.err.println("warning: could not rewrite server.xml ports: " + e.getMessage());
        }
    }

    /**
     * Build and run both the front-end and back-end synchronously
     * <br><br>
     * 1. download needed jar files<br>
     * 2. build the system into a deployable war file<br>
     * 3. set up a local tomcat server<br>
     * 4. deploy the war file to the local tomcat<br>
     * 5. run the local tomcat backend<br>
     * 6. run the local tomcat frontend<br>
     */
    public static void develop() {
        Process proc;
        buildSystem();
        setupTomcat();
        copyTree(BUILDDIR + "/exploded", "tomcat/webapps/ROOT");
        if (isWindows)
            runWait(true, "tomcat\\bin\\debug.cmd");
        else
            runWait(true, "tomcat/bin/debug");
        proc = runBackground("java -jar SimpleWebServer.jar -d src/main/frontend -p " + frontendPort);
        println("***** SERVER IS RUNNING *****");
        println("Server log can be viewed at " + cwd() + "/tomcat/logs/catalina.out or via the view-log command");
        println("You can browse to http://localhost:" + frontendPort + "   (do not use port " + backendPort + ")");
        println("The app can also be debugged at port " + debugPort);
        println("hit any key to stop tomcat");
        readChar();
        println("shutting down tomcat");
        if (isWindows)
            runWait(true, "tomcat\\bin\\stopdebug.cmd");
        else
            runWait(true, "tomcat/bin/shutdown.sh");
        killProcess(proc);
    }

    /**
     * Build and run the back-end asynchronously
     * <br><br>
     * 1. download needed jar files<br>
     * 2. build the system into a deployable war file<br>
     * 3. set up a local tomcat server<br>
     * 4. deploy the war file to the local tomcat<br>
     * 5. run the local tomcat backend<br>
     */
    public static void startBackend() {
        buildSystem();
        setupTomcat();
        copyTree(BUILDDIR + "/exploded", "tomcat/webapps/ROOT");
        if (isWindows)
            runWait(true, "tomcat\\bin\\debug.cmd");
        else
            runWait(true, "tomcat/bin/debug");
        println("***** SERVER IS RUNNING *****");
        println("Server log can be viewed at " + cwd() + "/tomcat/logs/catalina.out or via the view-log command");
        println("The app can also be debugged at port " + debugPort);
        println("To stop the backend, type 'bld stop-backend'");
    }

    /**
     * Stop the backend development server
     */
    public static void stopBackend() {
        println("shutting down tomcat");
        if (isWindows)
            runWait(true, "tomcat\\bin\\stopdebug.cmd");
        else
            runWait(true, "tomcat/bin/shutdown.sh");
    }

    /**
     * Start the frontend development server.
     */
    public static void startFrontend() {
        runBackground("java -jar SimpleWebServer.jar -d src/main/frontend");
        println("To stop the frontend, type 'bld stop-frontend'");
    }

    /**
     * Stop the front-end development server.
     */
    public static void stopFrontend() {
        stopFrontendServer();
    }

    /**
     * build the javdoc files
     */
    public static void javadoc() {
        libs();
        buildJavadoc("src/main/core", LIBS, BUILDDIR + "/javadoc", "JavaDocOverview.html");
    }

    /**
     * Remove:<br>
     * -- all files that were built<br><br>
     * Do not remove:<br>
     * -- the downloaded jar files, tomcat<br>
     * -- the IDE files
     */
    public static void clean() {
        rmTree(BUILDDIR);
        rmTree("build.work");  // used in the past
        rm("manual/Kiss.log");
        rm("manual/Kiss.aux");
        rm("manual/Kiss.toc");
    }

    /**
     * Remove:<br>
     * -- all files that were built<br>
     * -- the downloaded jar files, tomcat<br><br>
     * Do not remove:<br>
     * -- the IDE files
     */
    public static void realclean() {
        clean();
        rmRegex("src/main/frontend/lib", "jquery.*");
        delete(foreignLibs);
        rmTree("tomcat");
        rmRegex(".", "apache-tomcat-.*");
        rm("manual/Kiss.pdf");

        // remove old stuff
        rm("libs/json.jar");
        rmRegex(LIBS, "dynamic-loader-.*\\.jar");
        rmRegex(LIBS, "groovy-.*\\.jar");
        rmRegex(LIBS, "postgresql-.*\\.jar");
        rmRegex(LIBS, "sqlite-jdbc-.*\\.jar");

        /* libraries that don't have their version number in the file name
           must be removed from cache.
           Now we must include them with Kiss because they are no longer available through a CDN.
         */
        //removeFromCache("ag-grid-community.noStyle.min.js");
        //removeFromCache("ag-grid.min.css");
        //removeFromCache("ag-theme-balham.min.css");
    }

    /**
     * Remove:<br>
     * -- all files that were built<br>
     * -- the downloaded jar files, tomcat<br>
     * -- the IDE files
     */
    public static void ideclean() {
        realclean();

        rmTree(".project");
        rmTree(".settings");
        rmTree(".vscode");

        // IntelliJ
        rmTree(".idea");
        rmTree("out");
        rmRegex(".", ".*\\.iml");
        rmRegex("src", ".*\\.iml");

        // NetBeans
        rmTree("dist");
        rmTree("nbproject");
        rmTree("build");
        rm("nbbuild.xml");
    }

    /**
     * Specify the jars used by the system but not included in the distribution.
     * These are the jars that are to be downloaded by the build system.
     *
     * @return
     */
    private static ForeignDependencies buildForeignDependencies() {
        final ForeignDependencies dep = new ForeignDependencies();
        final String c3p0 = dep("c3p0.version");
        final String jakartaServlet = dep("jakarta-servlet-api.version");
        final String log4j = dep("log4j.version");
        final String mchange = dep("mchange-commons-java.version");
        final String mssql = dep("mssql-jdbc.version");
        final String ojdbc = dep("ojdbc10.version");
        final String slf4j = dep("slf4j.version");
        final String sqlite = dep("sqlite-jdbc.version");
        final String pdfbox = dep("pdfbox.version");
        final String metadataExtractor = dep("metadata-extractor.version");
        final String xmpcore = dep("xmpcore.version");
        final String jupiter = dep("junit-jupiter.version");
        final String platform = dep("junit-platform.version");
        final String apiguardian = dep("apiguardian.version");
        dep.add(LIBS, "https://repo1.maven.org/maven2/com/mchange/c3p0/" + c3p0 + "/c3p0-" + c3p0 + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/apache/groovy/groovy/" + groovyVer + "/groovy-" + groovyVer + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/jakarta/servlet/jakarta.servlet-api/" + jakartaServlet + "/jakarta.servlet-api-" + jakartaServlet + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/apache/logging/log4j/log4j-core/" + log4j + "/log4j-core-" + log4j + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/apache/logging/log4j/log4j-api/" + log4j + "/log4j-api-" + log4j + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/com/mchange/mchange-commons-java/" + mchange + "/mchange-commons-java-" + mchange + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/com/microsoft/sqlserver/mssql-jdbc/" + mssql + "/mssql-jdbc-" + mssql + ".jar");
        // Oracle has removed these files from their public repository
        //dep.add(LIBS, "https://repo1.maven.org/maven2/mysql/mysql-connector-java/9.2.0/mysql-connector-java-9.2.0.jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/com/oracle/ojdbc/ojdbc10/" + ojdbc + "/ojdbc10-" + ojdbc + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/postgresql/postgresql/" + postgresqlVer + "/postgresql-" + postgresqlVer + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/slf4j/slf4j-api/" + slf4j + "/slf4j-api-" + slf4j + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/slf4j/slf4j-simple/" + slf4j + "/slf4j-simple-" + slf4j + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/" + sqlite + "/sqlite-jdbc-" + sqlite + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/apache/pdfbox/pdfbox/" + pdfbox + "/pdfbox-" + pdfbox + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/apache/pdfbox/fontbox/" + pdfbox + "/fontbox-" + pdfbox + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/apache/pdfbox/pdfbox-io/" + pdfbox + "/pdfbox-io-" + pdfbox + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/com/drewnoakes/metadata-extractor/" + metadataExtractor + "/metadata-extractor-" + metadataExtractor + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/com/adobe/xmp/xmpcore/" + xmpcore + "/xmpcore-" + xmpcore + ".jar");
        // ag-grid appears to no longer be available through a CDN.  Therefore, I am simply including it with the Kiss distribution
        //dep.add("src/main/frontend/lib", "https://cdnjs.cloudflare.com/ajax/libs/ag-grid/25.1.0/ag-grid-community.noStyle.min.js");
        //dep.add("src/main/frontend/lib", "https://cdnjs.cloudflare.com/ajax/libs/ag-grid/25.1.0/styles/ag-grid.min.css");
        //dep.add("src/main/frontend/lib", "https://cdnjs.cloudflare.com/ajax/libs/ag-grid/25.1.0/styles/ag-theme-balham.min.css");

        // jUnit
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter/" + jupiter + "/junit-jupiter-" + jupiter + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter-params/" + jupiter + "/junit-jupiter-params-" + jupiter + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter-api/" + jupiter + "/junit-jupiter-api-" + jupiter + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/junit/jupiter/junit-jupiter-engine/" + jupiter + "/junit-jupiter-engine-" + jupiter + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/apiguardian/apiguardian-api/" + apiguardian + "/apiguardian-api-" + apiguardian + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console/" + platform + "/junit-platform-console-" + platform + ".jar");
        dep.add(LIBS, "https://repo1.maven.org/maven2/org/junit/platform/junit-platform-console-standalone/" + platform + "/junit-platform-console-standalone-" + platform + ".jar");
        return dep;
    }

    /**
     * This specifies the jar files used by the system that are included in the distribution.
     * (All are open-source but exist in other projects.)
     *
     * @return
     */
    private static LocalDependencies buildLocalDependencies() {
        final LocalDependencies dep = new LocalDependencies();
        dep.add(LIBS, "abcl.jar");
        return dep;
    }

    /**
     * Load {@code dependencies.properties} (the single source of truth for all
     * shared dependency versions) from the project root.  {@code bld} always
     * runs with the project root as the working directory, so a relative path
     * is correct.  A missing or unreadable file is fatal -- there is no sane
     * default version to fall back to.
     *
     * @return the populated {@link java.util.Properties}
     */
    private static java.util.Properties loadDeps() {
        final java.util.Properties props = new java.util.Properties();
        final java.nio.file.Path path = java.nio.file.Paths.get("dependencies.properties");
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(path)) {
            props.load(in);
        } catch (java.io.IOException e) {
            throw new RuntimeException("Unable to read " + path.toAbsolutePath()
                    + " -- bld must be run from the project root.  Cause: " + e.getMessage(), e);
        }
        return props;
    }

    /**
     * Look up a required dependency version from {@link #DEPS}.  A missing key
     * is a programming/configuration error (a typo here or a deleted line in
     * {@code dependencies.properties}) and fails loudly rather than silently
     * producing a {@code null}-versioned download URL.
     *
     * @param key the property key, e.g. {@code "groovy.version"}
     * @return the trimmed version string
     */
    private static String dep(String key) {
        final String value = DEPS.getProperty(key);
        if (value == null)
            throw new RuntimeException("dependencies.properties is missing required key: " + key);
        return value.trim();
    }

    /**
     * Read a text file relative to the project root, returning {@code null}
     * (rather than throwing) if it cannot be read.  Used by {@link #checkDeps()}
     * so a single unreadable file degrades to one reported problem instead of
     * aborting the whole consistency check.
     *
     * @param path project-root-relative path
     * @return the file contents as UTF-8 text, or {@code null} on any I/O error
     */
    private static String readTextOrNull(String path) {
        try {
            return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /**
     * Verify that every build tool in the repository agrees on the dependency
     * versions declared in {@code dependencies.properties}.  This is the safety
     * net for the places that cannot read that file at the right moment:
     * <ul>
     *   <li>Maven's {@code <properties>} block -- Maven resolves
     *       {@code <dependency><version>} during model building, before any
     *       plugin could inject an externally-loaded value, so the values are
     *       mirrored there by hand and this check enforces equality;</li>
     *   <li>the bootstrap jar filenames hard-coded in {@code bld},
     *       {@code bld.cmd}, {@code build.xml}, and {@code pom.xml} -- these run
     *       {@code javac} before any Java executes, so they cannot read the
     *       file;</li>
     *   <li>{@code build.gradle}, which must contain the loader that reads the
     *       file at configuration time.</li>
     * </ul>
     * Stale jars already present in {@code libs/} are reported as warnings only
     * (downloads are gitignored and are refreshed by {@code realclean libs}).
     * <br><br>
     * Any HARD inconsistency prints a report and exits the JVM with status 1.
     * {@code System.exit} is used deliberately: {@link BuildUtils#build} maps a
     * thrown exception to process exit code 0, which would let CI and the
     * pre-build gate pass on a real mismatch.  This task is invoked
     * automatically as the first step of {@link #libs()} (and therefore every
     * build path), in CI, and on demand via {@code ./bld check-deps}.
     */
    public static void checkDeps() {
        final java.util.List<String> errors = new java.util.ArrayList<>();
        final java.util.List<String> warnings = new java.util.ArrayList<>();

        // (1) Every key the rest of this method relies on must exist.
        final String[] requiredKeys = {
                "c3p0.version", "groovy.version", "jakarta-servlet-api.version",
                "log4j.version", "mchange-commons-java.version", "mssql-jdbc.version",
                "postgresql.version", "slf4j.version", "sqlite-jdbc.version",
                "jquery.version", "pdfbox.version", "metadata-extractor.version",
                "xmpcore.version", "ojdbc10.version", "mysql-connector.version",
                "junit-jupiter.version", "junit-platform.version", "apiguardian.version",
                "abcl.version", "commons-compress.version", "commons-io.version",
                "commons-lang3.version", "tomcat.version", "ag-grid.version"
        };
        for (String key : requiredKeys) {
            if (DEPS.getProperty(key) == null)
                errors.add("dependencies.properties is missing required key: " + key);
        }

        // (2) pom.xml <properties> must mirror dependencies.properties exactly.
        //     (Maven cannot read the file for <dependency> versions; see Javadoc.)
        final String[] pomKeys = {
                "c3p0.version", "groovy.version", "jakarta-servlet-api.version",
                "log4j.version", "mchange-commons-java.version", "mssql-jdbc.version",
                "postgresql.version", "slf4j.version", "sqlite-jdbc.version",
                "jquery.version", "pdfbox.version", "metadata-extractor.version",
                "ojdbc10.version", "mysql-connector.version", "junit-jupiter.version",
                "junit-platform.version", "apiguardian.version", "abcl.version",
                "commons-compress.version", "commons-io.version", "commons-lang3.version"
        };
        final String pom = readTextOrNull("pom.xml");
        if (pom == null) {
            errors.add("cannot read pom.xml to verify <properties> versions");
        } else {
            for (String key : pomKeys) {
                final String want = DEPS.getProperty(key);
                if (want == null)
                    continue;
                final java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("<" + java.util.regex.Pattern.quote(key) + ">\\s*([^<]*?)\\s*</"
                                + java.util.regex.Pattern.quote(key) + ">")
                        .matcher(pom);
                if (!m.find())
                    errors.add("pom.xml is missing the <properties> entry <" + key + "> (expected " + want + ")");
                else if (!m.group(1).equals(want))
                    errors.add("pom.xml <" + key + "> = " + m.group(1)
                            + " but dependencies.properties says " + want);
            }
        }

        // (3) Bootstrap jar filenames are hard-coded (javac runs before any Java);
        //     every script that names them must embed the version from the file.
        final String[][] bootstrap = {
                {"commons-compress", DEPS.getProperty("commons-compress.version")},
                {"commons-io", DEPS.getProperty("commons-io.version")},
                {"commons-lang3", DEPS.getProperty("commons-lang3.version")}
        };
        final String[] bootstrapFiles = {"bld", "bld.cmd", "build.xml", "pom.xml"};
        for (String fname : bootstrapFiles) {
            final String body = readTextOrNull(fname);
            if (body == null) {
                warnings.add("cannot read " + fname + " to verify bootstrap jar versions");
                continue;
            }
            for (String[] art : bootstrap) {
                if (art[1] == null)
                    continue;
                final String expected = art[0] + "-" + art[1] + ".jar";
                if (!body.contains(expected))
                    errors.add(fname + " does not reference the expected bootstrap jar "
                            + expected + " (dependencies.properties version drift?)");
            }
        }

        // (4) build.gradle must load the file (otherwise its versions would drift).
        final String gradle = readTextOrNull("build.gradle");
        if (gradle == null)
            errors.add("cannot read build.gradle");
        else if (!gradle.contains("dependencies.properties"))
            errors.add("build.gradle does not load dependencies.properties (versions would drift)");

        // (5) Stale jars already downloaded into libs/ -- WARN only.
        final java.util.Map<String, String> expectedLib = new java.util.LinkedHashMap<>();
        expectedLib.put("c3p0", DEPS.getProperty("c3p0.version"));
        expectedLib.put("groovy", DEPS.getProperty("groovy.version"));
        expectedLib.put("jakarta.servlet-api", DEPS.getProperty("jakarta-servlet-api.version"));
        expectedLib.put("log4j-core", DEPS.getProperty("log4j.version"));
        expectedLib.put("log4j-api", DEPS.getProperty("log4j.version"));
        expectedLib.put("mchange-commons-java", DEPS.getProperty("mchange-commons-java.version"));
        expectedLib.put("mssql-jdbc", DEPS.getProperty("mssql-jdbc.version"));
        expectedLib.put("ojdbc10", DEPS.getProperty("ojdbc10.version"));
        expectedLib.put("postgresql", DEPS.getProperty("postgresql.version"));
        expectedLib.put("slf4j-api", DEPS.getProperty("slf4j.version"));
        expectedLib.put("slf4j-simple", DEPS.getProperty("slf4j.version"));
        expectedLib.put("sqlite-jdbc", DEPS.getProperty("sqlite-jdbc.version"));
        expectedLib.put("pdfbox", DEPS.getProperty("pdfbox.version"));
        expectedLib.put("fontbox", DEPS.getProperty("pdfbox.version"));
        expectedLib.put("pdfbox-io", DEPS.getProperty("pdfbox.version"));
        expectedLib.put("metadata-extractor", DEPS.getProperty("metadata-extractor.version"));
        expectedLib.put("xmpcore", DEPS.getProperty("xmpcore.version"));
        expectedLib.put("junit-jupiter", DEPS.getProperty("junit-jupiter.version"));
        expectedLib.put("junit-jupiter-api", DEPS.getProperty("junit-jupiter.version"));
        expectedLib.put("junit-jupiter-engine", DEPS.getProperty("junit-jupiter.version"));
        expectedLib.put("junit-jupiter-params", DEPS.getProperty("junit-jupiter.version"));
        expectedLib.put("apiguardian-api", DEPS.getProperty("apiguardian.version"));
        expectedLib.put("junit-platform-console", DEPS.getProperty("junit-platform.version"));
        expectedLib.put("junit-platform-console-standalone", DEPS.getProperty("junit-platform.version"));
        expectedLib.put("commons-compress", DEPS.getProperty("commons-compress.version"));
        expectedLib.put("commons-io", DEPS.getProperty("commons-io.version"));
        expectedLib.put("commons-lang3", DEPS.getProperty("commons-lang3.version"));
        final java.io.File[] jars = new java.io.File(LIBS).listFiles();
        if (jars != null) {
            for (java.util.Map.Entry<String, String> e : expectedLib.entrySet()) {
                if (e.getValue() == null)
                    continue;
                // The trailing "-<digit>" boundary distinguishes e.g. pdfbox from
                // pdfbox-io and junit-jupiter from junit-jupiter-api.
                final java.util.regex.Pattern pat = java.util.regex.Pattern
                        .compile("^" + java.util.regex.Pattern.quote(e.getKey()) + "-([0-9][^\\\\/]*)\\.jar$");
                for (java.io.File f : jars) {
                    if (!f.isFile())
                        continue;
                    final java.util.regex.Matcher m = pat.matcher(f.getName());
                    if (m.matches() && !m.group(1).equals(e.getValue()))
                        warnings.add("libs/" + f.getName() + " is stale; dependencies.properties expects "
                                + e.getKey() + "-" + e.getValue() + ".jar  (run: ./bld realclean libs)");
                }
            }
        }

        // Report.
        for (String w : warnings)
            println("WARNING: " + w);
        if (errors.isEmpty()) {
            println("dependency versions consistent across Maven, Gradle, and bld");
            return;
        }
        println("");
        println("DEPENDENCY VERSION CHECK FAILED:");
        for (String er : errors)
            println("  - " + er);
        println("");
        println("Fix: edit dependencies.properties (the single source of truth), then mirror");
        println("those values into pom.xml's <properties> block.  See the header of");
        println("dependencies.properties for the full upgrade process.");
        System.exit(1);
    }

}
