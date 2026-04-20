package dev.jhnmachine.service;

import com.fasterxml.jackson.core.util.BufferRecycler;
import dev.jhnmachine.model.Library;
import dev.jhnmachine.model.Project;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.Buffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Properties;

public class GitService {
    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    public String cloneProjectRepository(Project project, Properties config) throws IOException {
        String username = URLEncoder.encode(config.getProperty("bitbucket_username"), StandardCharsets.UTF_8);
        String password = URLEncoder.encode(config.getProperty("bitbucket_password"), StandardCharsets.UTF_8);
        String repoBasePath = URLEncoder.encode(config.getProperty("bitbucket_server_url"), StandardCharsets.UTF_8);
        repoBasePath = repoBasePath.replace("https://", "@");
        String auth = String.format("https://%s:%s", username, password);
        String repoUrl = auth + String.format("%s/scm/%s/%s.git", repoBasePath, project.getBitbucketProjectKey().toLowerCase(), project.getBitbucketRepoSlug().toLowerCase());
        String repoPath = Paths.get("repos", project.getBitbucketRepoSlug()).toString();

        ProcessBuilder builder1 = new ProcessBuilder("git", "config", "--global", "core.longpaths", "true");
        builder1.redirectErrorStream(true);
        Process process1 = builder1.start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process1.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.info(line);
            }
        }

        if (!Files.exists(Paths.get(repoPath))) {
            logger.info("Cloning repository: {}", repoUrl);
            ProcessBuilder builder = new ProcessBuilder("git", "clone", repoUrl, repoPath);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    logger.info(line);
                }
            }
            try {
                int exitCode = process.waitFor();
                if (exitCode != 0) {
                    throw new IOException("Error cloning repository. Exit code: " + exitCode);
                }
                logger.info("Project repository successfully cloned: {}", repoPath);
            } catch (InterruptedException e) {
                throw new IOException("Error waiting for Git process: " + e.getMessage());
            }
        } else {
            logger.info("Project already cloned: {}", repoPath);
        }

        return repoPath;
    }

    public String cloneLibraryRepository(Library library, Properties config) throws IOException {
        String username = URLEncoder.encode(config.getProperty("bitbucket_username"), StandardCharsets.UTF_8);
        String password = URLEncoder.encode(config.getProperty("bitbucket_password"), StandardCharsets.UTF_8);
        String repoBasePath = URLEncoder.encode(config.getProperty("bitbucket_server_url"), StandardCharsets.UTF_8);
        repoBasePath = repoBasePath.replace("https://", "@");
        String auth = String.format("https://%s:%s", username, password);
        String repoUrl = auth + String.format("%s/scm/%s/%s.git", repoBasePath, library.getBitbucketProjectKey().toLowerCase(), library.getBitbucketRepoSlug().toLowerCase());
        String repoPath = Paths.get("repos", library.getBitbucketRepoSlug()).toString();

        ProcessBuilder builder1 = new ProcessBuilder("git", "config", "--global", "core.longpaths", "true");
        builder1.redirectErrorStream(true);
        Process process1 = builder1.start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process1.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.info(line);
            }
        }

        if (!Files.exists(Paths.get(repoPath))) {
            logger.info("Cloning library: {}", repoUrl);
            ProcessBuilder builder = new ProcessBuilder("git", "clone", repoUrl, repoPath);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    logger.info(line);
                }
            }
            try {
                int exitCode = process.waitFor();
                if (exitCode != 0) {
                    throw new IOException("Error cloning repository. Exit code: " + exitCode);
                }
                logger.info("Library repository successfully cloned: {}", repoPath);
            } catch (InterruptedException e) {
                throw new IOException("Error waiting for Git process: " + e.getMessage());
            }
        } else {
            logger.info("Library already cloned: {}", repoPath);
        }

        return repoPath;
    }

    public boolean createCommitWithGit(String repoPath, String commitMassage) {
        try {
            ProcessBuilder builder = new ProcessBuilder();
            builder.directory(new File(repoPath));
            builder.command("git", "add", ".");
            logger.info("Execution of add command: {}", String.join(" ", builder.command()));
            Process addProcess = builder.start();
            int addExitCode = addProcess.waitFor();
            if (addExitCode != 0) {
                logger.error("Error adding files. Exit code: {}", addExitCode);
                return false;
            }
            logger.info("Files added successfully.");

            builder.command("git", "commit", "-m", commitMassage);
            logger.info("Commit command execution {}", String.join(" ", builder.command()));
            Process commitProcess = builder.start();
            int commitExitCode = commitProcess.waitFor();
            if (commitExitCode != 0) {
                logger.error("Error while committing. Exit code: {}", commitExitCode);
                return false;
            }
            logger.info("Commit completed successfully.");

            builder.command("git", "push");
            logger.info("Push command execution {}", String.join(" ", builder.command()));
            Process pushProcess = builder.start();
            int pushExitCode = pushProcess.waitFor();
            if (pushExitCode != 0) {
                logger.error("Error while committing. Exit code: {}", pushExitCode);
                return false;
            }
            logger.info("Push completed successfully.");
            return true;
        } catch (IOException | InterruptedException e) {
            logger.error("Error executing Git commands: {}", e.getMessage());
            return false;
        }
    }

    public boolean checkoutBranch(String repoPath, String branchName) {
        try {
            ProcessBuilder builder = new ProcessBuilder("git", "checkout", branchName);
            builder.directory(new File(repoPath));
            builder.redirectErrorStream(true);

            logger.info("Execution of checkout command: {}", String.join(" ", builder.command()));
            Process process = builder.start();

            int exitCode = process.waitFor();
            if (exitCode != 0) {
                logger.error("Error checking out branch {}. Exit code: {}", branchName, exitCode);
                return false;
            }

            logger.info("Checkout completed successfully.");
            return true;
        } catch (IOException | InterruptedException e) {
            logger.error("Error checking out branch: {}", e.getMessage());
            return false;
        }
    }

    public String buildCommitMessage(List<String> updatedDependencies) {
        if (updatedDependencies.isEmpty()) {
            logger.info("No dependencies to update.");
            return "";
        }
        StringBuilder commitMessage = new StringBuilder("Updated the following dependencies:\n");
        for (String dependency : updatedDependencies) {
            commitMessage.append("- ").append(dependency).append("\n");
        }
        return commitMessage.toString();
    }

    public boolean pullLatestChanges(String repoPath) {
        try {
            ProcessBuilder builder = new ProcessBuilder("git", "pull");
            builder.directory(new File(repoPath));
            builder.redirectErrorStream(true);

            logger.info("Pull command execution: {}", String.join(" ", builder.command()));
            Process process = builder.start();
            int exitCode = process.waitFor();
            if (exitCode != 0){
                logger.error("Error while pulling changes. Exit code: {}", exitCode);
                return false;
            }

            logger.info("Pulling changes completed successfully.");
            return true;
        } catch (IOException | InterruptedException e){
            logger.error("Error while pulling changes: {}", e.getMessage());
            return false;
        }
    }
}
