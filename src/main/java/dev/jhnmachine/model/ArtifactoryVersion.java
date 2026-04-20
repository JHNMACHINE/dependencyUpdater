package dev.jhnmachine.model;

public class ArtifactoryVersion {
    private String version;
    private boolean integration;

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public boolean isIntegration() {
        return integration;
    }

    public void setIntegration(boolean integration) {
        this.integration = integration;
    }
}
