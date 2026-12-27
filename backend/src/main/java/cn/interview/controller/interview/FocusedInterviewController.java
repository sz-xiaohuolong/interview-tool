package cn.interview.controller.interview;

import cn.interview.service.interview.FocusedInterviewService;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api")
public class FocusedInterviewController {
    final FocusedInterviewService service;
    @org.springframework.beans.factory.annotation.Value("${app.demo:false}")
    private boolean demo;
    public FocusedInterviewController(FocusedInterviewService service){this.service=service;}
    @GetMapping("/health") public Map<String,Object> health(){var health=new java.util.HashMap<>(service.health());health.put("demo",demo);return health;}
    @GetMapping("/sessions") public List<ObjectNode> list(){return service.list();}
    @GetMapping("/sessions/{id}") public ObjectNode session(@PathVariable String id){return service.get(id);}
    @DeleteMapping("/sessions/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable String id){service.delete(id);}
    @GetMapping("/sessions/{id}/report") public ObjectNode report(@PathVariable String id){return service.report(id);}
    @PostMapping("/predictions") public ObjectNode predict(@RequestBody JsonNode body){return service.predict(body);}
    @GetMapping("/predictions") public List<ObjectNode> predictions(@RequestParam(required=false)String resumeId){return service.predictions(resumeId);}
}
