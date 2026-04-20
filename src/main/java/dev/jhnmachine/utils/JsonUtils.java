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

public class JsonUtils {
    private final Logger logger = LoggerFactory.getLogger(this.getClass());

    public List<Library> readLibrariesFromJson(String filename) throws IOException {
        ObjectMapper objectMapper = new ObjectMapper();
        try(InputStream inputStream = this.getClass().getClassLoader().getResourceAsStream(filename)){
            if (inputStream == null)
                throw new FileNotFoundException("File "+filename+" not found in resources.");
            return objectMapper.readValue(inputStream, new TypeReference<List<Library>>() {});
        }
    }

    public List<Project> readProjectsFromJson(String filename) throws IOException{
        ObjectMapper objectMapper = new ObjectMapper();
        try(InputStream inputStream = this.getClass().getClassLoader().getResourceAsStream(filename)){
            if (inputStream == null)
                throw new FileNotFoundException("File "+filename+" not found in resources.");
            return objectMapper.readValue(inputStream, new TypeReference<List<Project>>() {});
        }
    }
}
