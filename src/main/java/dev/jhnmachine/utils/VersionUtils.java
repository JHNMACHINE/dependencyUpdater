package dev.jhnmachine.utils;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.jhnmachine.model.Library;
import dev.jhnmachine.model.Project;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.MissingFormatArgumentException;

public class VersionUtils {
    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    public String incrementMinorVersion(String currentVersion){
        if (currentVersion == null || currentVersion.isEmpty()){
            logger.warn("Version string is null or empty");
            return null;
        }
        String baseversion;
        String suffix="";

        if (currentVersion.contains("-")){
            String[] versionParts = currentVersion.split("-", 2);
            baseversion = versionParts[0];
            suffix = "-" + versionParts[1];
        } else{
            baseversion = currentVersion;
        }

        String[] semanticParts = baseversion.split("\\.");
        if (semanticParts.length != 3){
            logger.warn("Invalid version format: {}", baseversion);
            return null;
        }

        try {
            int major = Integer.parseInt(semanticParts[0]);
            int patch = Integer.parseInt(semanticParts[1]);
            int minor = Integer.parseInt(semanticParts[2]);
            int nextMinor = minor + 1;

            return String.format("%d.%d.%d%s", major, patch, nextMinor, suffix);
        } catch (NumberFormatException e){
            logger.warn("Error parsing version number from: {}", baseversion);
            return null;
        }
    }
}
