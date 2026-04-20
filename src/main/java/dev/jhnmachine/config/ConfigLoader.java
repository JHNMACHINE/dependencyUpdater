package dev.jhnmachine.config;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public class ConfigLoader {
    private final Properties properties;

    public ConfigLoader() throws IOException{
        properties = new Properties();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("config.properties")){
            if (input == null)
                throw new FileNotFoundException("File config.properties not found in classpath.");
            properties.load(input);
        }
    }

    public Properties getProperties() {
        return properties;
    }

    public String getProperty(String key){
        return properties.getProperty(key);
    }

    public void validate(){
        String [] requiredKeys = {
                "artifactory_url", "artifactory_user","artifactory_password",
                "bitbucket_username","bitbucket_password","bitbucket_server_url","bitbucket_api_key",
                "jenkins_controller_auth_token",
                "branch_profile_mapping"
        };
        for (String key: requiredKeys){
            if (properties.getProperty(key) == null)
                throw new IllegalArgumentException("Missing key in config file: " + key);
        }
    }
}
