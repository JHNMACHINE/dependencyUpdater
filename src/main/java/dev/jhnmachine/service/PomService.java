package dev.jhnmachine.service;


import dev.jhnmachine.model.Library;
import dev.jhnmachine.model.Project;
import dev.jhnmachine.utils.VersionUtils;
import org.openrewrite.ExecutionContext;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.xml.XmlParser;
import org.openrewrite.xml.tree.Content;
import org.openrewrite.xml.tree.Xml;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class PomService {
    private static final Map<String, String> PREFIX_TO_GROUPID = Map.of("example", "it.project.library.com");
    private final Logger logger = LoggerFactory.getLogger(this.getClass());
    private final VersionUtils versionUtils = new VersionUtils();
    private final JenkinsService jenkinsService = new JenkinsService();
    private final GitService gitService = new GitService();
    private final ArtifactoryService artifactoryService = new ArtifactoryService();

    private static final Map<String, String> BRANCH_SUFFIXES = Map.of(
            "develop", "SNAPSHOT",
            "uat", "UAT",
            "master", "RELEASE"
    );

    public void updateLibrariesInOrder(List<Library> libraries, Properties config) {
        Map<String, Set<String>> dependencyMap = buildDependencyMap(libraries);
        List<String> sortedLibraries = topologicalSort(dependencyMap);

        for (String libraryName : sortedLibraries) {
            Library library = libraries.stream()
                    .filter(l -> l.getLibraryName().equals(libraryName))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Library not found: " + libraryName));

            try {
                updateLibrary(library, config);
            } catch (Exception e) {
                logger.error("Error updating library {}:{}", library.getLibraryName(), e.getMessage());
            }
        }
    }


    private Map<String, Set<String>> buildDependencyMap(List<Library> libraries) {
        Map<String, Set<String>> dependencyMap = new HashMap<>();
        for (Library library : libraries) {
            dependencyMap.put(library.getLibraryName(), new HashSet<>());
        }

        for (Library library : libraries) {
            for (String dependency : library.getDependencies()) {
                dependencyMap.get(library.getLibraryName()).add(dependency);
            }
        }
        return dependencyMap;
    }

    private static List<String> topologicalSort(Map<String, Set<String>> dependencyMap) {
        List<String> sortedLibraries = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        Set<String> currentlyVisiting = new HashSet<>();

        for (String library : dependencyMap.keySet()) {
            if (!visited.contains(library)) {
                visit(library, dependencyMap, visited, currentlyVisiting, sortedLibraries);
            }
        }

        return sortedLibraries;
    }

    private static void visit(String library, Map<String, Set<String>> dependencyMap, Set<String> visited, Set<String> currentlyVisiting, List<String> sortedLibraries) {
        if (currentlyVisiting.contains(library)) {
            throw new IllegalArgumentException("Cycle detected in dependencies: " + library);
        }

        if (!visited.contains(library)) {
            currentlyVisiting.add(library);
            for (String dependency : dependencyMap.get(library)) {
                visit(dependency, dependencyMap, visited, currentlyVisiting, sortedLibraries);
            }
            currentlyVisiting.remove(library);
            visited.add(library);
            sortedLibraries.add(library);
        }
    }

    private void updateLibrary(Library library, Properties config) throws IOException, InterruptedException {
        logger.info("Library update: {}", library.getLibraryName());

        String libraryRepoPath = gitService.cloneLibraryRepository(library, config);

        if (!gitService.checkoutBranch(libraryRepoPath, library.getBitbucketBranch())) {
            logger.error("Error while pulling changes");
            return;
        }

        String pomFileName = getPomFileNameForBranch(library.getBitbucketBranch());
        String pomFilePath = Paths.get(libraryRepoPath, pomFileName).toString();
        String pomContent = getFileContentFromLocalRepoLibrary(pomFilePath);

        if (pomContent == null) {
            logger.error("Unable to get contents of {} for library {}", pomFilePath, library.getLibraryName());
            return;
        }

        XmlParser parser = new XmlParser();
        ExecutionContext ctx = new InMemoryExecutionContext(Throwable::printStackTrace);

        List<SourceFile> parsed = parser.parse(ctx, pomContent).toList();

        if (parsed.isEmpty() || !(parsed.get(0) instanceof Xml.Document document)) {
            logger.error("Failed to parse POM for library: {}", library.getLibraryName());
            return;
        }

        Xml.Tag root = document.getRoot();
        if (root.getContent() == null) return;

        Optional<Xml.Tag> versionTagOp = root.getChild("version");
        if (versionTagOp.isEmpty()) return;
        Xml.Tag versionTag = versionTagOp.get();
        String currentVersion = versionTag.getValue().orElse("").trim();
        String nextVersion = versionUtils.incrementMinorVersion(currentVersion);

        if (nextVersion == null) {
            logger.error("Unable to increment version: {}", currentVersion);
            return;
        }

        logger.info("Increase version from {} to {}", currentVersion, nextVersion);
        Xml.Tag updatedVersiongTag = versionTag.withValue(nextVersion);
        root = root.withContent(
                root.getContent().stream()
                        .map(child -> (child instanceof Xml.Tag tag
                                && "version".equals(tag.getName()))
                                ? updatedVersiongTag : child
                        ).toList()
        );

        List<String> updatedDependencies = new ArrayList<>();
        updatedDependencies.add(String.format("%s from %s to %s", library.getLibraryName(), currentVersion, nextVersion));

        root = updateLibraryProperties(root, updatedDependencies);

        root = updateLibrariesDependencies(root, config, library.getBitbucketBranch(), updatedDependencies);

        if (root == null) {
            logger.error("Failed to update dependencies for library: {}", library.getLibraryName());
            return;
        }

        document = document.withRoot(root);
        String updatedPomContent = document.printAll();
        writeFileContentToLocalRepo(libraryRepoPath, pomFileName, updatedPomContent);

        String commitMessage = gitService.buildCommitMessage(updatedDependencies);

        if (commitMessage.isEmpty()) return;

        if (!gitService.createCommitWithGit(libraryRepoPath, commitMessage)) {
            logger.error("Error while committing library: {}", library.getLibraryName());
            return;
        }

        logger.info("Successfully committed for library: {}", library.getLibraryName());

        String jenkinsAuthToken = selectJenkinsToken(library, config);
        logger.info("Jenkins pipeline starting...");
        TimeUnit.MINUTES.sleep(1);
        jenkinsService.waitForJenkinsPipelineCompletion(library, jenkinsAuthToken);
        logger.info("Pipeline complete. proceed with the next steps.");
    }

    private Xml.Tag updateLibrariesDependencies(Xml.Tag root, Properties config, String branch, List<String> updatedDependencies) {
        Xml.Tag dependenciesTag = root.getChild("dependencies").orElse(null);
        if (dependenciesTag == null) {
            logger.info("No dependencies found in pom.xml");
            return null; // restituisci root senza modifiche
        }

        if (dependenciesTag.getContent() == null) return null;

        List<Content> updatedDepsContent = new ArrayList<>();

        for (Content child : dependenciesTag.getContent()) {
            if (child instanceof Xml.Tag dependencyTag && "dependency".equals(dependencyTag.getName())) {
                String groupId = getChildValue(dependencyTag, "groupId").orElse(null);
                String artifactId = getChildValue(dependencyTag, "artifactId").orElse(null);
                String currentVersion = getChildValue(dependencyTag, "version").orElse(null);

                if (groupId == null || artifactId == null || currentVersion == null) {
                    logger.info("Malformed dependency: missing groupId, artifactId, or version.");
                    updatedDepsContent.add(dependencyTag);
                    continue;
                }

                if (currentVersion.contains("-")) {
                    String[] versionParts = currentVersion.split("-");
                    String propertySuffix = versionParts[versionParts.length - 1].toUpperCase();
                    boolean isNumericSuffix = propertySuffix.matches("\\d+");
                    boolean isSnapshotOnDevelop = "SNAPSHOT".equals(propertySuffix) && "develop".equalsIgnoreCase(branch);
                    boolean isSuffixMatchesBranch = propertySuffix.equals(branch.toUpperCase());

                    if (!isNumericSuffix && !isSnapshotOnDevelop && !isSuffixMatchesBranch) {
                        logger.info("Ignored version with mismatched suffix: {} = {}", artifactId, currentVersion);
                        updatedDepsContent.add(dependencyTag);
                        continue;
                    }
                }
                String latestVersion = artifactoryService.getNextVersionFromJFrogForLibrary(config.getProperty("artifactory_url"), groupId, artifactId, config.getProperty("artifactory_user"), config.getProperty("artifactory_password"), branch, currentVersion);

                if (latestVersion != null && !latestVersion.equals(currentVersion)) {
                    logger.info("Updating dependency {}:{} from {} to {}", groupId, artifactId, currentVersion, latestVersion);

                    Xml.Tag updatedDependencyTag = updateChildTagValue(dependencyTag, latestVersion);
                    updatedDependencies.add(String.format("%s from %s to %s", artifactId, currentVersion, latestVersion));
                    updatedDepsContent.add(updatedDependencyTag);
                } else {
                    updatedDepsContent.add(dependencyTag);
                }
            } else {
                updatedDepsContent.add(child);
            }
        }

        Xml.Tag updatedDependenciesTag = dependenciesTag.withContent(updatedDepsContent);

        assert root.getContent() != null;

        List<Content> updatedRootContent = root.getContent().stream().map(child -> (child instanceof Xml.Tag tag && "dependencies".equals(tag.getName())) ? updatedDependenciesTag : child).toList();

        return root.withContent(updatedRootContent);
    }

    private Xml.Tag updateLibraryProperties(Xml.Tag root, List<String> updatedDependencies) {
        if (root.getContent() == null) {
            logger.info("Root content is null. Skipping property update.");
            return root;
        }

        Xml.Tag propertiesTag = root.getChildren().stream()
                .filter(tag -> "properties".equals(tag.getName()))
                .findFirst()
                .orElse(null);

        if (propertiesTag == null || propertiesTag.getContent() == null) {
            logger.error("No valid <properties> section found. Skipping property update.");
            return root;
        }

        Set<String> updatableProps = Set.of("example-library.version", "example-common.version");

        List<Content> updatePropsContent = propertiesTag.getContent().stream()
                .map(content -> {
                    if (content instanceof Xml.Tag tag) {
                        String name = tag.getName();
                        if (updatableProps.contains(name)) {
                            String current = tag.getValue().orElse("").trim();
                            String next = versionUtils.incrementMinorVersion(current);
                            if (next != null && !next.equals(current)) {
                                logger.info("Updating {} from {} to {}", name, current, next);
                                updatedDependencies.add(String.format("Property '%s' updated from '%s' to '%s'", name, current, next));
                                return tag.withValue(next);
                            }
                        }
                    }
                    return content;
                })
                .toList();

        Xml.Tag updatedPropertiesTag = propertiesTag.withContent(updatePropsContent);

        List<Content> updatedRootContent = root.getContent().stream()
                .map(c -> (c instanceof Xml.Tag t && "properties".equals(t.getName())) ? updatedPropertiesTag : c)
                .toList();
        return root.withContent(updatedRootContent);
    }

    private String selectJenkinsToken(Library library, Properties config) {
        if (library.getJenkinsControllerName().contains("-01")) {
            return config.getProperty("jenkins_controller1_auth_token");
        } else {
            return config.getProperty("jenkins_controller_auth_token");
        }
    }

    private void writeFileContentToLocalRepo(String repoPath, String filePath, String content) throws IOException {
        Path pomPath = Paths.get(repoPath, filePath);
        logger.info(String.valueOf(pomPath));
        Files.writeString(pomPath, content);
    }

    private void writeFilesContentToPomLocalRepo(String repoPath, String filePath, String content) throws IOException {
        Path pomPath = Paths.get(repoPath, filePath, "pom.xml");
        logger.info(String.valueOf(pomPath));
        Files.writeString(pomPath, content);
    }

    private Optional<String> getChildValue(Xml.Tag parent, String childName) {
        return parent.getChild(childName).flatMap(Xml.Tag::getValue);
    }

    private Xml.Tag updateChildTagValue(Xml.Tag parent, String newValue) {
        assert parent.getContent() != null;

        List<Content> newContent = parent.getContent().stream().map(child -> {
            if (child instanceof Xml.Tag tag && "version".equals(tag.getName())) {
                return tag.withValue(newValue);
            }
            return child;
        }).toList();

        return parent.withContent(newContent);
    }

    private String getFileContentFromLocalRepoLibrary(String pomFilePath) throws IOException {
        Path pomPath = Paths.get(pomFilePath);
        if (Files.exists(pomPath)) {
            return Files.readString(pomPath);
        }
        return null;
    }


    private String getPomFileNameForBranch(String branch) {
        return switch (branch.toLowerCase()) {
            case "master" -> "pom.xml";
            case "uat" -> "pom-uat.xml";
            case "develop" -> "pom-dev.xml";
            default -> throw new IllegalArgumentException("Branch non supportato: " + branch);
        };
    }


    public void updateProjects(List<Project> projects, Properties config) {
        for (Project project : projects) {
            try {
                logger.info("Project update: {}", project.getProjectName());
                updateProject(project, config);
            } catch (Exception e) {
                logger.info("Error while updating project {}: {}", project.getProjectName(), e.getMessage());
            }
        }
    }


    private void updateProject(Project project, Properties config) throws IOException {
        String repoPath = gitService.cloneProjectRepository(project, config);
        boolean checkoutSuccess = gitService.checkoutBranch(repoPath, project.getBitbucketBranch());
        if (!checkoutSuccess) {
            logger.error("Error checking out branch on updateProject: {}", project.getBitbucketBranch());
            return;
        }

        boolean pullSuccess = gitService.pullLatestChanges(repoPath);
        if (!pullSuccess) {
            logger.error("Error while pulling changes.");
            return;
        }


        String pomContent = getFileContentFromLocalRepo(repoPath, project.getBitbucketFilePath());
        if (pomContent == null) {
            logger.error("Unable to get pom.xml content for project: {}", project.getProjectName());
            return;
        }

        XmlParser parser = new XmlParser();
        ExecutionContext ctx = new InMemoryExecutionContext(Throwable::printStackTrace);
        List<SourceFile> parsed = parser.parse(ctx, pomContent).toList();
        if (parsed.isEmpty() || !(parsed.get(0) instanceof Xml.Document document)) {
            logger.info("Failed to parse POM for project: {}", project.getProjectName());
            return;
        }

        Xml.Tag root = document.getRoot();
        List<String> updatedDependencies = new ArrayList<>();

        if (!project.getBitbucketBranch().equalsIgnoreCase("master")) {
            logger.info("Non-master branch detected: {}", project.getBitbucketBranch());
            root = updateProfileWithBranch(project, config, project.getBitbucketBranch(), root, updatedDependencies);

        } else {
            List<String> branches = Arrays.asList("master", "uat", "develop");
            logger.info("Master branch detected: {} -> update all profiles: {}", project.getBitbucketBranch(), branches);
            for (String branch : branches) {
                root = updateProfileWithBranch(project, config, branch, root, updatedDependencies);
            }
        }


        // Costruisci nuovo documento con radice aggiornata
        Xml.Document updatedDocument = document.withRoot(root);
        String updatedPomContent = updatedDocument.printAll();

        writeFilesContentToPomLocalRepo(repoPath, project.getBitbucketFilePath(), updatedPomContent);

        String commitMessage = gitService.buildCommitMessage(updatedDependencies);
        if (commitMessage.isEmpty()) return;

        boolean commitSuccess = gitService.createCommitWithGit(repoPath, commitMessage);
        if (commitSuccess) {
            logger.info("Successfully committed for project: {}", project.getProjectName());
        } else {
            logger.info("Error while committing for project: {}", project.getProjectName());
        }
    }


    private Xml.Tag updateProfileWithBranch(Project project, Properties config, String branch, Xml.Tag root, List<String> updatedDependencies) {
        String targetProfileId = getTargetProfileId(config.getProperty("branch_profile_mapping"), branch, project.getBitbucketRepoSlug());
        if (targetProfileId == null) {
            logger.info("No profiles found for the branch: {}", branch);
            return root;
        }

        Xml.Tag targetProfile = findProfileById(root, targetProfileId);
        if (targetProfile == null) {
            Optional<Xml.Tag> maybePropertiesTag = root.getChildren().stream().filter(t -> "properties".equals(t.getName())).findFirst();

            if (maybePropertiesTag.isPresent()) {
                logger.info("Find root level <properties>. Updating properties.");
                Xml.Tag updatedProperties = updateProfileProperties(maybePropertiesTag.get(), config, branch, updatedDependencies);

                assert root.getContent() != null;
                List<Content> updatedContent = root.getContent().stream().map(child -> {
                    if (child instanceof Xml.Tag tag && "properties".equals(tag.getName())) {
                        return updatedProperties;
                    }
                    return child;
                }).collect(Collectors.toList());

                root = root.withContent(updatedContent);
            } else {
                logger.info("No <profiles> or <properties> elements found in pom.xml.");
            }
        } else {
            logger.info("targetProfile not null -> updateProfileProperties()");
            Xml.Tag updatedProfile = updateProfileProperties(targetProfile, config, branch, updatedDependencies);
            root = replaceTagById(root, updatedProfile, targetProfileId);
        }
        return root;
    }


    private Xml.Tag replaceTagById(Xml.Tag root, Xml.Tag updatedProfile, String targetId) {
        Optional<Xml.Tag> profilesTagOpt = root.getChildren().stream().filter(tag -> tag.getName().equals("profiles")).findFirst();
        if (profilesTagOpt.isEmpty()) {
            logger.info("<profiles> not found in root tag.");
            return root;
        }

        Xml.Tag profilesTag = profilesTagOpt.get();
        List<Xml.Tag> newProfilesContent = profilesTag.getChildren().stream().map(child -> {
            if (!child.getName().equals("profile")) return child;
            Optional<Xml.Tag> idTagOpt = child.getChildren().stream().filter(inner -> inner.getName().equals("id")).findFirst();

            if (idTagOpt.isPresent() && Objects.requireNonNull(idTagOpt.get().getContent()).stream()
                    .anyMatch(content -> content instanceof Xml.CharData && ((Xml.CharData) content)
                            .getText().trim().equals(targetId))) {
                return updatedProfile; // Sostituisce il profilo con quello aggiornato
            }
            return child;
        }).toList();

        Xml.Tag newProfilesTag = profilesTag.withContent(new ArrayList<>(newProfilesContent));
        List<Xml.Tag> newRootContent = root.getChildren().stream().map(child -> child.getName().equals("profiles") ? newProfilesTag : child).toList();
        return root.withContent(new ArrayList<>(newRootContent));
    }


    private String getFileContentFromLocalRepo(String repoPath, String filePath) throws IOException {
        Path pomPath;
        if (repoPath.contains("EBA")) {
            pomPath = Paths.get(repoPath, "pom.xml");
        } else {
            pomPath = Paths.get(repoPath, filePath, "pom.xml");
        }
        logger.info(String.valueOf(pomPath));
        if (Files.exists(pomPath)) {
            return Files.readString(pomPath);
        }
        return null;
    }


    private static String buildArtifactId(String[] parts) {
        return String.join("-", parts).toUpperCase();
    }


    private String getTargetProfileId(String branchProfileMapping, String branch, String projectName) {
        if (projectName != null && projectName.startsWith("EB") && projectName.contains("EBA") && "master".equalsIgnoreCase(branch)) {
            return "master";
        }

        return Arrays.stream(
                branchProfileMapping.split(","))
                .map(entry -> entry.split(":"))
                .filter(parts -> parts.length == 2 && parts[0].trim().equalsIgnoreCase(branch))
                .map(parts -> parts[1].trim())
                .findFirst()
                .orElse(null);
    }


    private Xml.Tag findProfileById(Xml.Tag root, String profileId) {
        Optional<Xml.Tag> profilesTag = root.getChildren().stream()
                .filter(t -> "profiles".equals(t.getName())).findFirst();

        if (profilesTag.isEmpty()) {
            logger.info("<profiles> element not found in pom.xml.");
            return null;
        }

        for (Xml.Tag profile : profilesTag.get().getChildren()) {
            if (!"profile".equals(profile.getName())) continue;

            Optional<Xml.Tag> idTag = profile.getChildren().stream().filter(t -> "id".equals(t.getName())).findFirst();

            if (idTag.isPresent() && idTag.get().getValue().isPresent()) {
                String idText = idTag.get().getValue().get().trim();
                if (profileId.equals(idText)) {
                    return profile;
                }
            }
        }
        logger.info("Profile with ID '{}' not found.", profileId);
        return null;
    }


    private Xml.Tag updateProfileProperties(Xml.Tag profileTag, Properties config, String currentBranch, List<String> updatedDependencies) {
        Optional<Xml.Tag> propertiesTagOpt = profileTag.getChildren().stream().filter(t -> "properties".equals(t.getName())).findFirst();

        if (propertiesTagOpt.isEmpty()) {
            logger.info("No properties found.");
            return null;
        }

        Xml.Tag propertiesTag = propertiesTagOpt.get();
        for (Xml.Tag property : propertiesTag.getChildren()) {
            String propertyName = property.getName();
            if (property.getValue().isEmpty()) continue;

            String currentVersion = property.getValue().get().trim();

            if (!propertyName.endsWith("-ver")) {
                logger.info("Property ignored because it does not end with '-ver': {}", propertyName);
                continue;
            }


            String baseName = propertyName.substring(0, propertyName.length() - "-ver".length());
            // Gestione dei suffissi nelle versioni

            if (currentVersion.contains("-")) {
                String[] versionParts = currentVersion.split("-");
                String propertySuffix = versionParts[versionParts.length - 1].toUpperCase();
                String expectedSuffix = BRANCH_SUFFIXES.getOrDefault(currentBranch.toLowerCase(), currentBranch.toUpperCase());
                boolean isNumericSuffix = propertySuffix.matches("\\d+");
                boolean isExpectedSuffix = propertySuffix.equalsIgnoreCase(expectedSuffix);

                if (!isNumericSuffix && !isExpectedSuffix) {
                    logger.info("Ignoring version with mismatched suffix: {} = {}", propertyName, currentVersion);
                    continue;
                }
            }

            String[] parts = baseName.split("-");
            if (parts.length < 2) {
                logger.info("Invalid property format: {}", propertyName);
                continue;
            }

            String groupId = buildGroupId(parts);
            String artifactId = buildArtifactId(parts);

            if ("XA-IBP-XML".equalsIgnoreCase(artifactId)) {
                logger.info("artifactId = {}, skip.", artifactId);
                continue;
            }

            String latestVersion = artifactoryService.getNextVersionFromJFrogForProject(config.getProperty("artifactory_url"), groupId, artifactId, config.getProperty("artifactory_user"), config.getProperty("artifactory_password"), currentBranch, currentVersion);

            if (latestVersion != null && !latestVersion.equals(currentVersion)) {
                logger.info("Updating property {} from {} to {}", propertyName, currentVersion, latestVersion);

                Xml.Tag updatedProperty = property.withValue(latestVersion);
                propertiesTag = propertiesTag.withContent(propertiesTag.getChildren().stream()
                        .map(child -> child == property ? updatedProperty : child)
                        .collect(Collectors.toList()));

                updatedDependencies.add(String.format("%s from %s to %s", artifactId, currentVersion, latestVersion));
                logger.info("Updated property added to list: {}", artifactId);
            } else {
                logger.info("No new versions for property found for: {}", artifactId);
            }
        }

        Xml.Tag finalPropertiesTag = propertiesTag;
        return profileTag.withContent(profileTag.getChildren().stream()
                .map(child -> "properties".equals(child.getName()) ? finalPropertiesTag : child)
                .collect(Collectors.toList()));

    }


    private static String buildGroupId(String[] parts) {
        if (parts.length == 0) {
            throw new IllegalArgumentException("Unable to build GroupId: No prefix found.");
        }
        String prefix = parts[0].toLowerCase();

        String groupId = PREFIX_TO_GROUPID.get(prefix);
        if (groupId != null) {
            return groupId;
        }

        // Se il prefisso non è nella mappa, usa il formato predefinito
        return "dev.jhnmachine." + prefix + ".it";
    }

}
