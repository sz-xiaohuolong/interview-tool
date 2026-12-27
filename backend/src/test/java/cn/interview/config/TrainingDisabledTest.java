package cn.interview.config;

import cn.interview.Application;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TrainingDisabledTest {
    @TempDir Path root;

    @Test void disabledTrainingDoesNotTouchMissingTables() throws Exception {
        try (var app = new SpringApplicationBuilder(Application.class).run("--app.data-dir=" + root,
                "--app.llm.provider=mock", "--app.training.enabled=false", "--server.port=0", "--logging.level.root=ERROR")) {
            var mvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) app).build();
            mvc.perform(get("/api/v2/status")).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
            mvc.perform(get("/api/training/available-materials"))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("V2_DISABLED"));
            mvc.perform(get("/api/sessions")).andExpect(status().isOk()).andExpect(content().json("[]"));
            mvc.perform(get("/api/interviews")).andExpect(status().isOk()).andExpect(content().json("[]"));
        }
    }
}
