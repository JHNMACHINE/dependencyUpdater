package dev.jhnmachine.model;

import java.util.List;

public class Library {
    private String libraryName;
    private String bitbucketProjectKey;
    private String bitbucketRepoSlug;
    private String bitbucketBranch;
    private String jenkinsControllerName;
    private List<String> dependencies;

    public String getLibraryName() {
        return libraryName;
    }

    public void setLibraryName(String libraryName) {
        this.libraryName = libraryName;
    }

    public String getBitbucketProjectKey() {
        return bitbucketProjectKey;
    }

    public void setBitbucketProjectKey(String bitbucketProjectKey) {
        this.bitbucketProjectKey = bitbucketProjectKey;
    }

    public String getBitbucketRepoSlug() {
        return bitbucketRepoSlug;
    }

    public void setBitbucketRepoSlug(String bitbucketRepoSlug) {
        this.bitbucketRepoSlug = bitbucketRepoSlug;
    }

    public String getBitbucketBranch() {
        return bitbucketBranch;
    }

    public void setBitbucketBranch(String bitbucketBranch) {
        this.bitbucketBranch = bitbucketBranch;
    }

    public List<String> getDependencies() {
        return dependencies;
    }

    public void setDependencies(List<String> dependencies) {
        this.dependencies = dependencies;
    }

    public String getJenkinsControllerName() {
        return jenkinsControllerName;
    }

    public void setJenkinsControllerName(String jenkinsControllerName) {
        this.jenkinsControllerName = jenkinsControllerName;
    }
}
