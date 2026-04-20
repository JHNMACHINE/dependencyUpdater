package dev.jhnmachine;

import dev.jhnmachine.config.ConfigLoader;
import dev.jhnmachine.model.Library;
import dev.jhnmachine.model.Project;
import dev.jhnmachine.service.PomService;
import dev.jhnmachine.utils.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.Properties;

public class Main {
    private static final Logger logger = LoggerFactory.getLogger(Main.class);
    private static final String appsFilename = "apps.json";
    private static final String libraryFilename = "libraries.json";


    public static void main(String[] args) {
        try{
            ConfigLoader configLoader = new ConfigLoader();
            configLoader.validate();
            Properties config = configLoader.getProperties();

            JsonUtils jsonUtils = new JsonUtils();
            PomService pomService = new PomService();

            List<Library> libraries = jsonUtils.readLibrariesFromJson(libraryFilename);
            pomService.updateLibrariesInOrder(libraries, config);

            List<Project> projects = jsonUtils.readProjectsFromJson(appsFilename);
            pomService.updateProjects(projects, config);

            logger.info("Update completed successfully");
        } catch (IOException e) {
            logger.error("Error while updating dependencies: {}", e.getMessage());
        }
    }
}