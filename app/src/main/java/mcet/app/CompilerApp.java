package mcet.app;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.Priority;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;

// --- Imports for In-Memory Compiler ---
import org.eclipse.jdt.core.compiler.IProblem;
import org.eclipse.jdt.internal.compiler.Compiler;
import org.eclipse.jdt.internal.compiler.DefaultErrorHandlingPolicies;
import org.eclipse.jdt.internal.compiler.ICompilerRequestor;
import org.eclipse.jdt.internal.compiler.IErrorHandlingPolicy;
import org.eclipse.jdt.internal.compiler.IProblemFactory;
import org.eclipse.jdt.internal.compiler.CompilationResult;
import org.eclipse.jdt.internal.compiler.ast.CompilationUnitDeclaration;
import org.eclipse.jdt.internal.compiler.batch.CompilationUnit;
import org.eclipse.jdt.internal.compiler.env.ICompilationUnit;
import org.eclipse.jdt.internal.compiler.env.INameEnvironment;
import org.eclipse.jdt.internal.compiler.impl.CompilerOptions;
import org.eclipse.jdt.internal.compiler.problem.DefaultProblemFactory;
import org.eclipse.jdt.internal.compiler.problem.ProblemReporter;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration; // <-- Correct Duration import
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional; // <-- Import for New File dialog
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
// Note: We will use the full path for javafx.util.Duration to avoid conflicts

public class CompilerApp extends Application {

    // --- Configuration ---
    private final String THEME_COLOR = "#004a99"; // MCET Theme
    private final String SUCCESS_COLOR = "-fx-text-fill: #008800;";
    private final String ERROR_COLOR = "-fx-text-fill: #DD0000;";

    private Stage primaryStage;
    private CodeArea codeArea;
    private TextArea problemsArea; // <-- For live errors
    private TextArea consoleArea;  // <-- For run output
    private TreeView<Path> projectTree;
    private TabPane leftTabPane;
    private Button saveButton;
    private TextArea questionsArea;

    private Path projectRoot;
    private Path currentOpenFile;
    private Path tempDir;

    // --- Regex to find class name ---
    private static final Pattern CLASS_NAME_PATTERN = Pattern.compile(
            "(?:public\\s+|protected\\s+|private\\s+|\\s*)class\\s+([A-Za-z0-9_]+)"
    );

    // --- ECJ In-Memory Compiler Setup ---
    private final IProblemFactory problemFactory = new DefaultProblemFactory(Locale.getDefault());
    private final CompilerOptions compilerOptions;
    private final IErrorHandlingPolicy errorHandlingPolicy = DefaultErrorHandlingPolicies.proceedWithAllProblems();
    private final INameEnvironment nameEnvironment = new INameEnvironment() {
        public org.eclipse.jdt.internal.compiler.env.NameEnvironmentAnswer findType(char[][] c) { return null; }
        public org.eclipse.jdt.internal.compiler.env.NameEnvironmentAnswer findType(char[] t, char[][] p) { return null; }
        public boolean isPackage(char[][] p, char[] n) { return true; }
        public void cleanup() {}
    };

    public CompilerApp() {
        // Configure compiler options
        compilerOptions = new CompilerOptions();
        compilerOptions.complianceLevel = org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants.JDK1_8;
        compilerOptions.sourceLevel = org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants.JDK1_8;
        compilerOptions.targetJDK = org.eclipse.jdt.internal.compiler.classfmt.ClassFileConstants.JDK1_8;
    }


    @Override
    public void start(Stage primaryStage) throws IOException {
        this.primaryStage = primaryStage;
        primaryStage.setTitle("MCETian CodeLab");
        tempDir = Files.createTempDirectory("mcet-compiler-");
        BorderPane root = new BorderPane();

        // --- 1. Top Bar (Logo, Title, Run Button) ---
        Image logo = new Image(getClass().getResourceAsStream("logo.png"));
        ImageView logoView = new ImageView(logo);
        logoView.setFitHeight(40);
        logoView.setPreserveRatio(true);
        Label title = new Label("MCETian CodeLab");
        title.setFont(Font.font("Arial", 20));
        title.setStyle("-fx-text-fill: white;");
        
        Button runButton = new Button("▶ Run Project");
        runButton.setStyle("-fx-font-weight: bold; -fx-background-color: #4CAF50; -fx-text-fill: white;");
        runButton.setOnAction(e -> runProject());
	// --- ADD THIS BLOCK FOR THE SAVE BUTTON ---
        saveButton = new Button("💾 Save File");
        saveButton.setStyle("-fx-font-weight: bold; -fx-background-color: #007BFF; -fx-text-fill: white;");
        saveButton.setOnAction(e -> saveCurrentFile());
        // --- END OF NEW BLOCK ---

        HBox topBar = new HBox(10);
        topBar.setPadding(new Insets(10));
        topBar.setAlignment(Pos.CENTER_LEFT);
        topBar.setStyle("-fx-background-color: " + THEME_COLOR + ";");
        
        VBox spacer = new VBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
	topBar.getChildren().addAll(logoView, title, spacer, saveButton, runButton);
        
        // --- 2. Menu Bar (WITH NEW PROJECT/FILE) ---
        MenuBar menuBar = new MenuBar();
        Menu fileMenu = new Menu("File");
        MenuItem newProjectItem = new MenuItem("New Project...");
        newProjectItem.setOnAction(e -> createNewProject()); // <-- NEW
        MenuItem newFileItem = new MenuItem("New File...");
        newFileItem.setOnAction(e -> createNewFile()); // <-- NEW
        MenuItem openItem = new MenuItem("Open Project...");
        openItem.setOnAction(e -> openProject());
        MenuItem saveItem = new MenuItem("Save File");
        saveItem.setAccelerator(new KeyCodeCombination(KeyCode.S, KeyCombination.CONTROL_DOWN));
        saveItem.setOnAction(e -> saveCurrentFile());
        fileMenu.getItems().addAll(newProjectItem, newFileItem, openItem, new SeparatorMenuItem(), saveItem);
        menuBar.getMenus().add(fileMenu);

        root.setTop(new VBox(menuBar, topBar));

        // --- 3. Center (Split into 3 panels) ---
        SplitPane mainSplit = new SplitPane();
        root.setCenter(mainSplit);

        // --- Left Panel (Project & Questions) ---
        projectTree = new TreeView<>();
        projectTree.setShowRoot(false);
        projectTree.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                TreeItem<Path> item = projectTree.getSelectionModel().getSelectedItem();
                if (item != null && item.isLeaf() && item.getValue().toString().endsWith(".java")) {
                    loadFileToEditor(item.getValue());
                }
            }
        });
        Tab projectTab = new Tab("Project", projectTree);
        
        questionsArea = new TextArea("Open a project to see questions...");
        questionsArea.setEditable(false);
        questionsArea.setWrapText(true);
        Tab questionsTab = new Tab("Questions", questionsArea);
        
        leftTabPane = new TabPane(projectTab, questionsTab);
        leftTabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        
        // --- Right Panel (Code & Output) ---
        codeArea = new CodeArea();
        codeArea.setParagraphGraphicFactory(LineNumberFactory.get(codeArea));
        codeArea.setStyle("-fx-font-family: 'Monospaced'; -fx-font-size: 14;");
        
        // --- Bottom TabPane for Problems and Console ---
        problemsArea = new TextArea();
        problemsArea.setEditable(false);
        problemsArea.setFont(Font.font("Monospaced", 13));
        problemsArea.setWrapText(true);
        Tab problemsTab = new Tab("Problems (Live)", problemsArea);

        consoleArea = new TextArea();
        consoleArea.setEditable(false);
        consoleArea.setFont(Font.font("Monospaced", 13));
        consoleArea.setWrapText(true);
        Tab consoleTab = new Tab("Console (Run)", consoleArea);

        TabPane bottomTabPane = new TabPane(problemsTab, consoleTab);
        bottomTabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        
        SplitPane rightSplit = new SplitPane(new BorderPane(codeArea), bottomTabPane);
        rightSplit.setOrientation(Orientation.VERTICAL);
        rightSplit.setDividerPositions(0.7);
        
        mainSplit.getItems().addAll(leftTabPane, rightSplit);
        mainSplit.setDividerPositions(0.25);

        // --- 4. Set Scene & Show ---
        Scene scene = new Scene(root, 1400, 900);
        primaryStage.setScene(scene);
        primaryStage.show();

        // --- 5. Wire up Live Compile (for single file) ---
        javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1)); // Uses full path
        pause.setOnFinished(event -> liveCompileSingleFile(codeArea.getText()));
        codeArea.textProperty().addListener((obs, oldText, newText) -> {
            pause.playFromStart();
        });
    }

    // --- NEW: Method to Create a New Project ---
    private void createNewProject() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Create or Select New Project Folder");
        File selectedDir = chooser.showDialog(primaryStage);
        if (selectedDir != null) {
            // Treat this as opening a (possibly new/empty) project
            openProject(selectedDir.toPath());
        }
    }

    // --- NEW: Method to Create a New File ---
    private void createNewFile() {
        if (projectRoot == null) {
            consoleArea.setText("Please open a project first!");
            return;
        }

        TextInputDialog dialog = new TextInputDialog("NewFile.java");
        dialog.setTitle("Create New File");
        dialog.setHeaderText("Enter a name for your new Java file:");
        dialog.setContentText("Name:");

        Optional<String> result = dialog.showAndWait();
        result.ifPresent(name -> {
            if (!name.endsWith(".java")) {
                name += ".java";
            }
            Path newFilePath = projectRoot.resolve(name);
            try {
                String defaultContent = "public class " + name.replace(".java", "") + " {\n\n    public static void main(String[] args) {\n        System.out.println(\"Hello, MCETian!\");\n    }\n\n}\n";
                Files.writeString(newFilePath, defaultContent);
                loadProjectTree(projectRoot); // Refresh the file tree
                loadFileToEditor(newFilePath); // Open the new file
            } catch (IOException e) {
                consoleArea.setText("Failed to create file: " + e.getMessage());
            }
        });
    }

    /**
     * Called from the "File > Open Project" menu.
     */
    private void openProject() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Open Java Project");
        File selectedDir = chooser.showDialog(primaryStage);
        if (selectedDir != null) {
            openProject(selectedDir.toPath());
        }
    }
    
    /**
     * Helper to open a project from a given path.
     */
    private void openProject(Path dirPath) {
        projectRoot = dirPath;
        primaryStage.setTitle("MCETian CodeLab - " + projectRoot.getFileName());
        loadProjectTree(projectRoot);
        loadQuestions(projectRoot);
    }

    /**
     * Recursively populates the Project TreeView.
     */
    private void loadProjectTree(Path rootDir) {
        TreeItem<Path> rootItem = new TreeItem<>(rootDir);
        try (var stream = Files.walk(rootDir, 2)) {
            List<Path> items = stream
                .filter(path -> !path.equals(rootDir) && !path.getFileName().toString().startsWith("."))
                .collect(Collectors.toList());
            
            for (Path path : items) {
                 rootItem.getChildren().add(new TreeItem<>(path));
            }
        } catch (IOException e) {
            consoleArea.setText("Failed to read project tree: " + e.getMessage());
        }
        projectTree.setRoot(rootItem);
    }
    
    /**
     * Loads a questions.md or questions.txt file if it exists.
     */
    private void loadQuestions(Path rootDir) {
        Path qFile = rootDir.resolve("questions.md");
        if (!Files.exists(qFile)) {
            qFile = rootDir.resolve("questions.txt");
        }
        
        if (Files.exists(qFile)) {
            try {
                questionsArea.setText(Files.readString(qFile));
            } catch (IOException e) {
                questionsArea.setText("Could not load questions file.");
            }
        } else {
            questionsArea.setText("No 'questions.md' or 'questions.txt' file found in project root.");
        }
    }

    /**
     * Loads a file from the tree into the editor.
     */
    private void loadFileToEditor(Path javaFile) {
        try {
            String content = Files.readString(javaFile);
            codeArea.replaceText(content);
            currentOpenFile = javaFile;
            liveCompileSingleFile(content); // Compile it as soon as it's opened
        } catch (IOException e) {
            consoleArea.setText("Error loading file: " + e.getMessage());
        }
    }

/**
     * Saves the content of the editor back to the file.
     * -- NOW WITH VISUAL FEEDBACK --
     */
    private void saveCurrentFile() {
        if (currentOpenFile != null) {
            try {
                Files.writeString(currentOpenFile, codeArea.getText());
                
                // --- Start Feedback ---
                Platform.runLater(() -> {
                    // 1. Show message in console (as before)
                    consoleArea.setText("Saved " + currentOpenFile.getFileName());
                    
                    // 2. Give visual feedback on the button
                    String originalText = saveButton.getText();
                    saveButton.setText("✅ Saved!");
                    // Change style to green
                    saveButton.setStyle("-fx-font-weight: bold; -fx-background-color: #4CAF50; -fx-text-fill: white;"); 

                    // 3. Set a timer to change it back after 2 seconds
                    javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(2));
                    pause.setOnFinished(e -> {
                        saveButton.setText("💾 Save File"); // Set text back
                        // Set style back to blue
                        saveButton.setStyle("-fx-font-weight: bold; -fx-background-color: #007BFF; -fx-text-fill: white;"); 
                    });
                    pause.play();
                });
                // --- End Feedback ---
                
            } catch (IOException e) {
                Platform.runLater(() -> consoleArea.setText("Error saving file: " + e.getMessage()));
            }
        } else {
            Platform.runLater(() -> consoleArea.setText("No file open to save."));
        }
    }
    
    /**
     * Helper to find the class name in a string of code.
     */
    private String findClassName(String code) {
        Matcher matcher = CLASS_NAME_PATTERN.matcher(code);
        if (matcher.find()) {
            return matcher.group(1); // Return the first class name found
        }
        return "Test"; // Default fallback
    }

    /**
     * FAST In-Memory "Live Compile" for the CURRENTLY OPEN file.
     */
    /**
     * FAST "Live Compile" for the CURRENTLY OPEN file.
     * This uses the external compiler process (like runCompiledCode) but DOES NOT
     * run the code. It only checks for errors.
     */
    private void liveCompileSingleFile(String code) {
        if (code.isBlank() || currentOpenFile == null) {
            return; 
        }
        
        // We still need to find the class name for the temp file
        String className = findClassName(code);

        CompletableFuture.runAsync(() -> {
            try {
                // --- This logic is copied from runCompiledCode ---
                // 1. Save Code to Temp File
                Path sourceFile = tempDir.resolve(className + ".java");
                Files.writeString(sourceFile, code);

                // 2. Set up the compiler command
                String appJarPath = "libs/app.jar";
                String ecjJarPath = "libs/ecj-3.40.0-unsigned.jar";
                String cp = String.join(File.pathSeparator, appJarPath, ecjJarPath);
                String mainClass = "org.eclipse.jdt.internal.compiler.batch.Main";

                ProcessBuilder compileProcess = new ProcessBuilder(
                        "java",
                        "-cp", cp,
                        mainClass,
                        "-d", tempDir.toString(), // Output to temp dir
                        sourceFile.toAbsolutePath().toString()
                );

                // 3. Run the compile process
                Process p = compileProcess.start();
                p.waitFor();
                
                String errors = readStream(p.getErrorStream());
                
                // --- This is the new UI Update ---
                if (!errors.trim().isEmpty()) {
                     // Found errors, show them in the problemsArea
                     Platform.runLater(() -> {
                        problemsArea.setStyle(ERROR_COLOR);
                        problemsArea.setText("--- LIVE PROBLEMS ---\n" + errors);
                     });
                } else {
                    // No errors found, show a success message
                    Platform.runLater(() -> {
                        problemsArea.setStyle(SUCCESS_COLOR);
                        problemsArea.setText("--- LIVE: No errors detected in this file ---");
                    });
                }
            } catch (Exception e) {
                // Catch any errors from the process itself
                Platform.runLater(() -> {
                    problemsArea.setStyle(ERROR_COLOR);
                    problemsArea.setText("Critical Live Compile Error: " + e.getMessage());
                });
            }
        });
    }

    /**
     * SLOW "Run" button. Compiles ALL files in the project to disk,
     * then finds the main method and runs it.
     */
    private void runProject() {
        if (projectRoot == null) {
            consoleArea.setText("Please open a project folder first (File > Open Project).");
            return;
        }

        Platform.runLater(() -> consoleArea.setText("Building project..."));
        saveCurrentFile(); 

        CompletableFuture.runAsync(() -> {
            List<String> javaFiles = null;
            try {
                // --- 1. Find all .java files in the project ---
                javaFiles = Files.walk(projectRoot)
                        .filter(path -> path.toString().endsWith(".java"))
                        .map(path -> path.toAbsolutePath().toString())
                        .collect(Collectors.toList());
                
                if (javaFiles.isEmpty()) {
                    Platform.runLater(() -> consoleArea.setText("No .java files found in project."));
                    return;
                }

                // --- 2. Compile (for real, to disk) ---
                //
                // THIS IS THE FIX.
                // The CWD for './gradlew app:run' is '.../MCETCompilerApp/app'.
                // The correct relative path is 'libs/...'.
                // We also put app.jar FIRST to ensure our custom errors are used.
                //
                String appJarPath = "libs/app.jar";
                String ecjJarPath = "libs/ecj-3.40.0-unsigned.jar";
                String cp = String.join(File.pathSeparator, appJarPath, ecjJarPath); // <-- app.jar is FIRST
                String mainClass = "org.eclipse.jdt.internal.compiler.batch.Main";

                List<String> command = new ArrayList<>();
                command.add("java");
                command.add("-cp");
                command.add(cp);
                command.add(mainClass);
                command.add("-d"); 
                command.add(tempDir.toString()); 
                command.addAll(javaFiles); 
                
                ProcessBuilder compileProcess = new ProcessBuilder(command);
                Process p = compileProcess.start();
                p.waitFor();
                
                String errors = readStream(p.getErrorStream());
                String output = readStream(p.getInputStream());
                String compilerOutput = (errors.isEmpty() ? output : errors).trim();

                // --- 3. Check for Compile Errors ---
                if (!compilerOutput.isEmpty()) {
                    Platform.runLater(() -> {
                        consoleArea.setStyle(ERROR_COLOR);
                        consoleArea.setText(compilerOutput); // Show errors in CONSOLE
                    });
                    return;
                }
                
                // --- 4. Find the 'main' class to run ---
                String mainClassName = null;
                for (String javaFile : javaFiles) { 
                    String content = Files.readString(Path.of(javaFile));
                    if (content.contains("public static void main(String[] args)")) {
                        mainClassName = findClassName(content); // Use our helper
                        if (mainClassName != null) break; 
                    }
                }

                if (mainClassName == null) {
                    Platform.runLater(() -> {
                        consoleArea.setStyle(ERROR_COLOR);
                        consoleArea.setText("Build Succeeded, but no 'public static void main(String[] args)' method was found in any file.");
                    });
                    return; 
                }

                // --- 5. Run the compiled code ---
                ProcessBuilder runProcess = new ProcessBuilder(
                        "java", "-cp", tempDir.toString(), mainClassName
                );
                Process pRun = runProcess.start();
                pRun.waitFor();

                String runErrors = readStream(pRun.getErrorStream());
                String runOutput = readStream(pRun.getInputStream());

                // 4. Show the program's output
                Platform.runLater(() -> {
                    consoleArea.setStyle(runErrors.isEmpty() ? SUCCESS_COLOR : ERROR_COLOR);
                    consoleArea.setText("--- PROGRAM OUTPUT ---\n" + (runErrors.isEmpty() ? runOutput : runErrors));
                });

            } catch (Exception e) {
                Platform.runLater(() -> {
                    consoleArea.setStyle(ERROR_COLOR);
                    consoleArea.setText("Critical Error: " + e.getMessage());
                });
            }
        });
    }
    
    /**
     * THIS IS THE "LIVE COMPILE" RUN HELPER.
     * It also needs the correct path.
     */
    private void runCompiledCode(String code, String className) {
        CompletableFuture.runAsync(() -> {
            try {
                // 1. Save Code to Temp File
                Path sourceFile = tempDir.resolve(className + ".java");
                Files.writeString(sourceFile, code);

                // --- 2. THIS IS THE FIX ---
                // The CWD for './gradlew app:run' is '.../MCETCompilerApp/app'.
                // The correct relative path is 'libs/...'.
                // We also put app.jar FIRST to ensure our custom errors are used.
                //
                String appJarPath = "libs/app.jar";
                String ecjJarPath = "libs/ecj-3.40.0-unsigned.jar";
                String cp = String.join(File.pathSeparator, appJarPath, ecjJarPath); // <-- app.jar is FIRST
                String mainClass = "org.eclipse.jdt.internal.compiler.batch.Main";

                ProcessBuilder compileProcess = new ProcessBuilder(
                        "java",
                        "-cp", cp,
                        mainClass,
                        "-d", tempDir.toString(), // Output to temp dir
                        sourceFile.toAbsolutePath().toString()
                );

                Process p = compileProcess.start();
                p.waitFor();
                
                String errors = readStream(p.getErrorStream());
                
                if (!errors.trim().isEmpty()) {
                     Platform.runLater(() -> {
                        // This is just a live-compile, so show errors in the "Problems" tab
                        problemsArea.setStyle(ERROR_COLOR);
                        problemsArea.setText("--- LIVE COMPILE FAILED ---\n" + errors);
                    });
                    return;
                }

                // 3. Run the compiled code
                ProcessBuilder runProcess = new ProcessBuilder(
                        "java",
                        "-cp", tempDir.toString(),
                        className
                );
                Process pRun = runProcess.start();
                pRun.waitFor();

                String runErrors = readStream(pRun.getErrorStream());
                String runOutput = readStream(pRun.getInputStream());

                // 4. Show the program's output in the CONSOLE
                Platform.runLater(() -> {
                    consoleArea.setStyle(runErrors.isEmpty() ? SUCCESS_COLOR : ERROR_COLOR);
                    consoleArea.setText("--- PROGRAM OUTPUT ---\n" + (runErrors.isEmpty() ? runOutput : runErrors));
                });

            } catch (Exception e) {
                Platform.runLater(() -> {
                    consoleArea.setStyle(ERROR_COLOR);
                    consoleArea.setText("Critical Error: " + e.getMessage());
                });
            }
        });
    }

    /**
     * Helper utility to read output from a process.
     */
    private String readStream(java.io.InputStream is) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        return sb.toString();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
