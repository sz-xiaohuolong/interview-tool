package cn.interview.controller.training;

import cn.interview.config.TrainingConfiguration;
import cn.interview.service.training.InputPreparationService;

import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TrainingStatusController {
    private final Environment environment;
    private final InputPreparationService inputs;
    public TrainingStatusController(Environment environment, InputPreparationService inputs) { this.environment = environment; this.inputs = inputs; }
    @GetMapping({"/api/training/status", "/api/v2/status"})
    Map<String, Boolean> status() { return Map.of("enabled", TrainingConfiguration.enabled(environment)); }
    @GetMapping({"/api/training/available-materials", "/api/v2/available-materials"})
    Object availableMaterials(@RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return inputs.availableMaterials(cursor, limit);
    }
}
