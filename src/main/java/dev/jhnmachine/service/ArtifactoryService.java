package dev.jhnmachine.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.jhnmachine.model.ArtifactoryResponse;
import dev.jhnmachine.model.ArtifactoryVersion;
import org.apache.http.HttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class ArtifactoryService {
    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    private static final Map<String, String> BRANCH_SUFFIXES = Map.of(
            "develop", "SNAPSHOT",
            "uat", "UAT",
            "master", "RELEASE"
    );

    private static final Map<String, String> BRANCH_SUFFIXES_PROJECTS = Map.of(
            "develop", "SNAPSHOT",
            "uat", "UAT"
    );

    public String getNextVersionFromJFrogForLibrary(String artifactoryUrl, String groupId, String artifactId, String artifactoryUser, String artifactoryPassword, String currentBranch, String currentVersion) {
        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            String jfrogUrl = String.format("%s/api/search/versions?g=%s&a=%s", artifactoryUrl, groupId, artifactId);
            HttpGet request = new HttpGet(jfrogUrl);

            String auth = artifactoryUser + ":" + artifactoryPassword;
            String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
            request.setHeader("Authorization", "Basic " + encodedAuth);
            HttpResponse response = httpClient.execute(request);
            if (response.getStatusLine().getStatusCode() == 200) {
                String responseBody = EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
                ObjectMapper mapper = new ObjectMapper();

                ArtifactoryResponse artifactoryResponse = mapper.readValue(responseBody, ArtifactoryResponse.class);
                List<String> versions = artifactoryResponse.getResults().stream()
                        .map(ArtifactoryVersion::getVersion)
                        .toList();
                String expectedSuffix = BRANCH_SUFFIXES.getOrDefault(currentBranch.toLowerCase(), currentBranch.toUpperCase());
                List<String> branchVersions = versions.stream()
                        .filter(version -> version != null && version.toUpperCase().endsWith("-" + expectedSuffix))
                        .toList();

                return findLatestVersionLibrary(branchVersions, currentVersion);
            } else if (response.getStatusLine().getStatusCode() == 401) {
                logger.warn("Library not found on JFrog: {}", response.getStatusLine().getStatusCode());
                return null;
            } else {
                logger.warn("Error in request to Jfrog: {}:{}", jfrogUrl, response.getStatusLine().getStatusCode());
                return null;
            }
        } catch (IOException e) {
            return null;
        }
    }

    public String getNextVersionFromJFrogForProject(String artifactoryUrl, String groupId, String artifactId, String artifactoryUser, String artifactoryPassword, String currentBranch, String currentVersion) {
        try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
            String jfrogUrl = String.format("%s/api/search/versions?g=%s&a=%s", artifactoryUrl, groupId, artifactId);
            logger.info("Update for {}:{}", groupId, artifactId);
            HttpGet request = new HttpGet(jfrogUrl);
            String auth = artifactoryUser + ":" + artifactoryPassword;
            String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
            request.setHeader("Authorization", "Basic " + encodedAuth);
            HttpResponse response = httpClient.execute(request);
            if (response.getStatusLine().getStatusCode() == 200) {
                String responseBody = EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
                ObjectMapper mapper = new ObjectMapper();
                // Deserializza la risposta JSON
                ArtifactoryResponse artifactoryResponse = mapper.readValue(responseBody, ArtifactoryResponse.class);
                // Ottieni la lista delle versioni
                List<String> versions = artifactoryResponse.getResults().stream()
                        .map(ArtifactoryVersion::getVersion) // Estrae solo il campo "version"
                        .toList();
                // Ottieni il suffisso atteso in base al branch
                String expectedSuffix = BRANCH_SUFFIXES_PROJECTS.getOrDefault(currentBranch.toLowerCase(), currentBranch.toUpperCase());

                // Filtra le versioni in base al branch
                List<String> branchVersions;
                if ("master".equalsIgnoreCase(currentBranch)) {
                    // Master: versioni solo numeriche (no suffisso)
                    branchVersions = versions.stream()
                            .filter(version -> version != null && version.matches("\\d+\\.\\d+\\.\\d+"))
                            .collect(Collectors.toList());
                } else {
                    // Altri branch: versioni che finiscono con il suffisso (es. -uat, -SNAPSHOT)
                    branchVersions = versions.stream()
                            .filter(version -> version != null && version.toUpperCase().endsWith("-" + expectedSuffix))
                            .collect(Collectors.toList());
                }

                // Trova la prossima versione semantica
                return findLatestVersionProject(branchVersions, currentVersion);
            } else {
                logger.info("Error in request to JFrog: {}:{}", jfrogUrl, response.getStatusLine().getStatusCode());
                return null;
            }
        } catch (IOException e) {
            logger.info("Error in request to JFrog: {}", e.getMessage());
            return null;
        }
    }

    private String findLatestVersionLibrary(List<String> versions, String currentVersion) {
        if (versions == null || versions.isEmpty()){
            logger.warn("No version found for the current branch.");
            return null;
        }

        if (!currentVersion.contains("-")){
            logger.warn("Invalid currentVersion format {}", currentVersion);
            return null;
        }

        String branchSuffix = currentVersion.substring(currentVersion.lastIndexOf("-"));


        List<String> branchVersions = versions.stream()
                .filter(version -> version.endsWith(branchSuffix))
                .sorted((v1, v2) -> compareSemanticVersion(
                        v1.replace(branchSuffix, ""),
                        v2.replace(branchSuffix, "")
                ))
                .toList();
        return branchVersions.get(branchVersions.size() - 1);
    }

    private String findLatestVersionProject(List<String> versions, String currentVersion){
        if (versions == null || versions.isEmpty()){
            logger.warn("No version found for the current branch.");
            return null;
        }

        List<String> branchVersions;

        if (!currentVersion.contains("-")){
            branchVersions = versions.stream()
                    .filter(version -> version != null && version.matches("\\d+\\.\\d+\\.\\d+"))
                    .sorted(this::compareSemanticVersion)
                    .toList();
        } else {
            String branchSuffix = currentVersion.substring(currentVersion.lastIndexOf("-"));

           branchVersions = versions.stream()
                    .filter(version -> version.endsWith(branchSuffix))
                    .sorted((v1, v2) -> compareSemanticVersion(
                            v1.replace(branchSuffix, ""),
                            v2.replace(branchSuffix, "")
                    ))
                    .toList();
        }

        if (branchVersions.isEmpty()){
            logger.warn("No matching version found after filtering.");
            return null;
        }

        return branchVersions.get(branchVersions.size() - 1);
    }

    private int compareSemanticVersion(String v1, String v2) {
        try {
            String[] parts1 = v1.split("\\.");
            String[] parts2 = v2.split("\\.");
            for (int i = 0; i< Math.max(parts1.length, parts2.length); i++){
                int num1 = (i < parts1.length) ? Integer.parseInt(parts1[i]) : 0;
                int num2 = (i < parts2.length) ? Integer.parseInt(parts2[i]) : 0;
                if (num1 != num2){
                    return Integer.compare(num1, num2);
                }
            }
            return 0;
        } catch (NumberFormatException e){
            return 0;
        }
    }
}
