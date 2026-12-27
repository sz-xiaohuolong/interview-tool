package cn.interview.controller.training;

import cn.interview.common.ApiResponses;
import cn.interview.service.training.TrainingRecordRemovalService;
import cn.interview.service.training.ReviewService;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/training", "/api/v2"})
class ReviewController {
    final ReviewService service;
    final TrainingRecordRemovalService removal;
    ReviewController(ReviewService service,TrainingRecordRemovalService removal) {this.service=service;this.removal=removal;}
    @GetMapping("/review-import-preview") Object preview(@RequestParam String sessionId) {return service.preview(sessionId);}
    @PostMapping("/review-imports") Object importReport(@RequestBody JsonNode body) {return ApiResponses.created(service.importReport(body));}
    @GetMapping("/review-items") Object list(@RequestParam(required=false) String cursor,@RequestParam(defaultValue="20") int limit,@RequestParam(required=false) String status) {return service.list(cursor,limit,status);}
    @GetMapping("/review-item-for-source") Object source(@RequestParam String sessionId,@RequestParam int questionIndex){return service.source(sessionId,questionIndex);}
    @DeleteMapping("/review-items/{id}") Object delete(@PathVariable String id,@RequestBody JsonNode body){return removal.review(id,body);}
    @GetMapping("/review-items/{id}") Object item(@PathVariable String id) {return service.get(id);}
    @GetMapping("/operations/{id}") Object operation(@PathVariable String id) {return service.operation(id);}
}
