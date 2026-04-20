package dev.jhnmachine.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.jhnmachine.model.Library;
import org.apache.http.HttpHeaders;
import org.apache.http.HttpStatus;
import org.apache.http.client.config.CookieSpecs;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.*;

public class JenkinsService {
    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    public void waitForJenkinsPipelineCompletion(Library library, String authToken) throws InterruptedException {
        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(1);

        long maxWaitTime = 15 * 60 * 1000; // 15 min
        long pollingInterval = 30 * 1000; // 30 sec

        CompletableFuture<String> pipelineStatusFuture = new CompletableFuture<>();

        Runnable pollingTask = () -> {
            try {
                String status = getJenkinsPipelineStatus(library, authToken);
                if (status != null) {
                    switch (status.toUpperCase()) {
                        case "SUCCESS":
                            pipelineStatusFuture.complete("SUCCESS");
                            break;
                        case "FAILURE":
                        case "UNSTABLE":
                        case "ABORTED":
                            pipelineStatusFuture.completeExceptionally(
                                    new RuntimeException("Pipeline finished with status: " + status)
                            );
                            break;
                        case "NULL":
                            logger.info("Pipeline in progress... please wait.");
                            break;
                        default:
                            logger.info("Pipeline in progress (current status: {})... please wait.", status);
                            break;
                    }
                } else {
                    logger.info("Pipeline in progress... please wait.");
                }
            } catch (IOException e) {
                pipelineStatusFuture.completeExceptionally(e);
            }
        };

        ScheduledFuture<?> pollingFuture = scheduler.scheduleAtFixedRate(
                pollingTask, 0, pollingInterval, TimeUnit.MILLISECONDS
        );

        try {
            String status = pipelineStatusFuture.get(maxWaitTime, TimeUnit.MILLISECONDS);

            if ("SUCCESS".equals(status)) {
                logger.info("Pipeline completed successfully");
            }
        } catch (TimeoutException e) {
            logger.error("Timeout: the pipeline did not complete within the maximum time.");
            throw new RuntimeException("Timeout: the pipeline did not complete within the maximum time.");
        } catch (ExecutionException e) {
            logger.error("Error waiting for pipeline: {}", e.getCause().getMessage());
            throw new RuntimeException("Error waiting for pipeline: " + e.getCause().getMessage());
        } finally {
            pollingFuture.cancel(true);
            scheduler.shutdown();
        }
    }

    private String getJenkinsPipelineStatus(Library library, String authToken) throws IOException {
        String url = String.format("%s/job/%s/job/%s/job/%s/lastBuild/api/json",
                library.getJenkinsControllerName(),
                library.getBitbucketProjectKey(),
                library.getBitbucketRepoSlug().toLowerCase(),
                library.getBitbucketBranch()
        );

        if (!url.startsWith("https://")) {
            url = "https://" + url;
        }
        HttpGet request = new HttpGet(url);
        String encodedAuth = Base64.getEncoder()
                .encodeToString(authToken.getBytes(StandardCharsets.UTF_8));

        request.setHeader(HttpHeaders.AUTHORIZATION, "Basic " + encodedAuth);
        request.setHeader(HttpHeaders.ACCEPT, "application/json");
        request.setHeader(HttpHeaders.CONTENT_TYPE, "application/json");

        try (CloseableHttpClient httpClient = HttpClients.custom()
                .setDefaultRequestConfig(RequestConfig.custom()
                        .setCookieSpec(CookieSpecs.STANDARD)
                        .build())
                .build()
        ) {
            CloseableHttpResponse response = httpClient.execute(request);

            int statusCode = response.getStatusLine().getStatusCode();

            if (statusCode == HttpStatus.SC_OK) {
                String responseBody = EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
                ObjectMapper mapper = new ObjectMapper();
                JsonNode rootNode = mapper.readTree(responseBody);

                String displayName = rootNode.path("fullDisplayName").asText();
                String result = rootNode.path("result").asText();
                logger.info("Pipeline {} STATUS: {}", displayName, result.contains("null") ? "IN PROGRESS" : result);
                return result;
            } else {
                logger.error("Failed to get pipeline status. Status code: {}, Reason: {}", statusCode, response.getStatusLine().getReasonPhrase());
                if (statusCode == HttpStatus.SC_UNAUTHORIZED){
                    logger.error("Authentication failed. Please check your credentials.");
                }
                return null;
            }
        }
    }
}
