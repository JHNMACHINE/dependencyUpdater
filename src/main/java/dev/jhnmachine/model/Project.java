package dev.jhnmachine.model;

public class Project {
    private String projectName;
    private String bitbucketProjectKey;
    private String bitbucketRepoSlug;
    private String bitbucketFilePath;
    private String bitbucketBranch;

    public String getProjectName() {
        return projectName;
    }

    public void setProjectName(String projectName) {
        this.projectName = projectName;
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

    public String getBitbucketFilePath() {
        return bitbucketFilePath;
    }

    public void setBitbucketFilePath(String bitbucketFilePath) {
        this.bitbucketFilePath = bitbucketFilePath;
    }

    public String getBitbucketBranch() {
        return bitbucketBranch;
    }

    public void setBitbucketBranch(String bitbucketBranch) {
        this.bitbucketBranch = bitbucketBranch;
    }
}
