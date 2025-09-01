import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

public class IntelliJProjectSetupCLI {

    // ANSI colors
    public static final String RESET = "\u001B[0m";
    public static final String GREEN = "\u001B[32m";
    public static final String CYAN = "\u001B[36m";
    public static final String YELLOW = "\u001B[33m";
    public static final String RED = "\u001B[31m";
    public static final String PURPLE = "\u001B[35m";

    private static boolean useColors = true;
    
    private static void createGitignore(Path projectRoot) {
    Path gitignore = projectRoot.resolve(".gitignore");
    if (Files.exists(gitignore)) return; // don’t overwrite if exists

    List<String> ignoreContent = Arrays.asList(
        ".idea/",
        "*.iml",
        "*.log",
        "*.class"
    );

    try {
        Files.write(gitignore, ignoreContent);
        printlnColor(GREEN, ".gitignore created to ignore .idea/ and *.iml files.");
    } catch (IOException e) {
        e.printStackTrace();
        printlnColor(RED, "Failed to create .gitignore file.");
    }
}


    public static void main(String[] args) {
        detectOS();
        Scanner scanner = new Scanner(System.in);
        printlnColor(GREEN, "Welcome Deepjyoti!");

        // 1. Root folder
        Path rootPath = getValidDirectory(scanner, "Enter root folder containing pojo and businessnew: ");

        // 2. Check folders
        Path pojoFolder = rootPath.resolve("pojo");
        Path businessFolder = rootPath.resolve("businessnew");
        if (!Files.exists(pojoFolder) || !Files.exists(businessFolder)) {
            printlnColor(RED, "Folders 'pojo' or 'businessnew' not found!");
            return;
        }

        // 3. Module and project names
        String moduleName = getNonEmptyInput(scanner, "Enter module name: ");
        String projectName = getNonEmptyInput(scanner, "Enter project name: ");

        // 4. Project structure
        Path projectRoot = rootPath.resolve("Ideaprogram").resolve(projectName);
        Path srcPath = projectRoot.resolve("src/tsys/com/Java/ri").resolve(moduleName);
        Path beansPath = srcPath.resolve("beans");
        Path modulesPath = srcPath.resolve("modules");
        Path constantsPath = srcPath.resolve("constants");

        createDirectories(beansPath, modulesPath, constantsPath);

        // 5. Preview files
        previewFiles(pojoFolder, "POJO Files");
        previewFiles(businessFolder, "BusinessNew Files");

        // 6. Confirm copy
        if (!confirm(scanner, "Proceed to copy files? (y/n): ")) {
            printlnColor(YELLOW, "Operation cancelled.");
            return;
        }

        // 7. Copy files
        copyFilesWithProgress(pojoFolder, beansPath, constantsPath);
        copyFilesWithProgress(businessFolder, modulesPath, null);

        // 8. IntelliJ setup
        try {
            setupIntelliJProject(projectRoot, projectName, srcPath);
            printlnColor(GREEN, "IntelliJ project files created successfully!");
        } catch (Exception e) {
            e.printStackTrace();
            printlnColor(RED, "Failed to create IntelliJ project files.");
        }

        // 9. Git setup
        try {
            checkGitInstalled();
            runCommand(projectRoot, Arrays.asList("git", "init"));

            System.out.print((useColors ? CYAN : "") + "Enter remote Git repo URL (leave blank to skip): " + (useColors ? RESET : ""));
            String remoteUrl = scanner.nextLine().trim();
            if (!remoteUrl.isEmpty()) {
                runCommand(projectRoot, Arrays.asList("git", "remote", "add", "origin", remoteUrl));
            }

            String branch;
            if (!remoteUrl.isEmpty()) {
                branch = selectRemoteBranch(scanner, projectRoot, remoteUrl);
                checkoutBranch(projectRoot, branch);
            } else {
                branch = getNonEmptyInput(scanner, "Enter branch to push changes to (e.g., master, dev_25.10): ");
                runCommand(projectRoot, Arrays.asList("git", "checkout", "-b", branch));
            }
            // After copying files and before git add
            createGitignore(projectRoot);

            // Only add the src folder
            runCommand(projectRoot, Arrays.asList("git", "add", "src"));


            // Safely unstage build.gradle and Jenkinsfile if they exist locally
            Path buildGradle = projectRoot.resolve("build.gradle");
            Path jenkinsFile = projectRoot.resolve("Jenkinsfile");
            if (Files.exists(buildGradle)) runCommand(projectRoot, Arrays.asList("git", "restore", "--staged", "build.gradle"));
            if (Files.exists(jenkinsFile)) runCommand(projectRoot, Arrays.asList("git", "restore", "--staged", "Jenkinsfile"));

            runCommand(projectRoot, Arrays.asList("git", "commit", "-m", "Initial project setup"));

            if (!remoteUrl.isEmpty()) {
                runCommand(projectRoot, Arrays.asList("git", "push", "-u", "origin", branch));
            }

            printlnColor(GREEN, "\nProject setup complete and initial commit done!");

        } catch (Exception e) {
            e.printStackTrace();
            printlnColor(RED, "Git operations failed.");
        }
    }

    // ======================= Remote branch selection =========================
    private static String selectRemoteBranch(Scanner scanner, Path projectRoot, String remoteUrl) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("git", "ls-remote", "--heads", remoteUrl);
        pb.directory(projectRoot.toFile());
        Process p = pb.start();
        BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
        List<String> branches = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.contains("refs/heads/")) {
                branches.add(line.substring(line.indexOf("refs/heads/") + "refs/heads/".length()));
            }
        }
        p.waitFor();

        if (branches.isEmpty()) {
            printlnColor(YELLOW, "No remote branches found. You will create a new branch.");
            return getNonEmptyInput(scanner, "Enter name of the branch to create: ");
        }

        printlnColor(CYAN, "Available remote branches:");
        for (int i = 0; i < branches.size(); i++) {
            System.out.println((i + 1) + ": " + branches.get(i));
        }

        System.out.print("Enter the number of the branch to push to or type a new branch name: ");
        String input = scanner.nextLine().trim();

        try {
            int index = Integer.parseInt(input);
            if (index >= 1 && index <= branches.size()) {
                return branches.get(index - 1);
            }
        } catch (NumberFormatException ignored) {
            // user typed a new branch name
        }
        return input; // return new branch name
    }

    // ======================= Checkout branch safely =========================
    private static void checkoutBranch(Path projectRoot, String branch) throws IOException, InterruptedException {
        // Fetch remote branches
        runCommand(projectRoot, Arrays.asList("git", "fetch", "origin"));
        // Check if branch exists remotely
        ProcessBuilder pb = new ProcessBuilder("git", "ls-remote", "--heads", "origin", branch);
        pb.directory(projectRoot.toFile());
        Process p = pb.start();
        p.waitFor();
        if (p.exitValue() == 0) {
            // Branch exists remotely
            runCommand(projectRoot, Arrays.asList("git", "checkout", "-b", branch, "origin/" + branch));
        } else {
            // Branch does not exist remotely, create locally
            runCommand(projectRoot, Arrays.asList("git", "checkout", "-b", branch));
        }
    }

    // ======================= IntelliJ Setup =========================
    private static void setupIntelliJProject(Path projectRoot, String projectName, Path srcPath) throws IOException {
        Path ideaFolder = projectRoot.resolve(".idea");
        Files.createDirectories(ideaFolder);

        String miscXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<project version=\"4\">\n" +
                "  <component name=\"ProjectRootManager\" version=\"2\" project-jdk-name=\"Java 17\" project-jdk-type=\"JavaSDK\" />\n" +
                "</project>";
        Files.write(ideaFolder.resolve("misc.xml"), miscXml.getBytes());

        String modulesXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<project version=\"4\">\n" +
                "  <component name=\"ProjectModuleManager\">\n" +
                "    <modules>\n" +
                "      <module fileurl=\"file://$PROJECT_DIR$/" + projectName + ".iml\" filepath=\"$PROJECT_DIR$/" + projectName + ".iml\" />\n" +
                "    </modules>\n" +
                "  </component>\n" +
                "</project>";
        Files.write(ideaFolder.resolve("modules.xml"), modulesXml.getBytes());

        String imlContent = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<module type=\"JAVA_MODULE\" version=\"4\">\n" +
                "  <component name=\"NewModuleRootManager\">\n" +
                "    <content url=\"file://$MODULE_DIR$/src\">\n" +
                "      <sourceFolder url=\"file://$MODULE_DIR$/src\" isTestSource=\"false\" />\n" +
                "    </content>\n" +
                "    <orderEntry type=\"inheritedJdk\" />\n" +
                "    <orderEntry type=\"sourceFolder\" forTests=\"false\" />\n" +
                "  </component>\n" +
                "</module>";
        Files.write(projectRoot.resolve(projectName + ".iml"), imlContent.getBytes());
    }

    // ======================= Common Methods =========================
    private static void detectOS() {
        String os = System.getProperty("os.name").toLowerCase();
        useColors = !os.contains("win") || System.console() != null;
    }

    private static void printlnColor(String color, String msg) {
        System.out.println((useColors ? color : "") + msg + (useColors ? RESET : ""));
    }

    private static Path getValidDirectory(Scanner scanner, String prompt) {
        while (true) {
            System.out.print((useColors ? CYAN : "") + prompt + (useColors ? RESET : ""));
            String input = scanner.nextLine().trim();
            Path path = Paths.get(input);
            if (Files.exists(path) && Files.isDirectory(path)) return path;
            printlnColor(RED, "Invalid directory. Try again.");
        }
    }

    private static String getNonEmptyInput(Scanner scanner, String prompt) {
        while (true) {
            System.out.print((useColors ? CYAN : "") + prompt + (useColors ? RESET : ""));
            String input = scanner.nextLine().trim();
            if (!input.isEmpty()) return input;
            printlnColor(RED, "Input cannot be empty!");
        }
    }

    private static void createDirectories(Path... paths) {
        try {
            for (Path path : paths) Files.createDirectories(path);
            printlnColor(GREEN, "Project directories created successfully!");
        } catch (IOException e) {
            e.printStackTrace();
            printlnColor(RED, "Failed to create directories.");
        }
    }

    private static void previewFiles(Path folder, String title) {
        printlnColor(PURPLE, "\nPreview of " + title + ":");
        try (Stream<Path> files = Files.walk(folder)) {
            files.filter(Files::isRegularFile)
                    .forEach(f -> System.out.println(" - " + f.getFileName()));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static boolean confirm(Scanner scanner, String message) {
        System.out.print((useColors ? YELLOW : "") + message + (useColors ? RESET : ""));
        String input = scanner.nextLine().trim().toLowerCase();
        return input.equals("y") || input.equals("yes");
    }

    private static void copyFilesWithProgress(Path sourceDir, Path targetDir, Path constantsDir) {
        try (Stream<Path> paths = Files.walk(sourceDir)) {
            List<Path> fileList = paths.filter(Files::isRegularFile)
                    .collect(Collectors.toList());

            int total = fileList.size();
            int count = 0;

            for (Path path : fileList) {
                String fileName = path.getFileName().toString();
                Path target = targetDir;
                if (constantsDir != null && fileName.matches(".*Cons\\.java$")) {
                    target = constantsDir;
                }
                Files.copy(path, target.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
                count++;
                System.out.printf("\rCopied %d/%d: %s", count, total, fileName);
            }
            System.out.println("\n" + (useColors ? GREEN : "") + "All files copied successfully!" + (useColors ? RESET : ""));
        } catch (IOException e) {
            e.printStackTrace();
            printlnColor(RED, "Error while copying files.");
        }
    }

    private static void runCommand(Path dir, List<String> command) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(dir.toFile());
        pb.inheritIO();
        Process p = pb.start();
        p.waitFor();
    }

    private static void checkGitInstalled() throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("git", "--version");
        Process p = pb.start();
        int exit = p.waitFor();
        if (exit != 0) throw new RuntimeException("Git is not installed or not in PATH.");
    }
}

