package dev.jhnmachine.model;

import java.util.List;

public class ArtifactoryResponse {
    private List<ArtifactoryVersion> results;

    public List<ArtifactoryVersion> getResults() {
        return results;
    }

    public void setResults(List<ArtifactoryVersion> results) {
        this.results = results;
    }
}
