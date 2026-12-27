package cn.interview.controller.training;

import cn.interview.common.ApiResponses;
import cn.interview.service.training.TrainingRecordRemovalService;
import cn.interview.service.training.PracticeService;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping({"/api/training", "/api/v2"})
class PracticeController {
    final PracticeService s;final TrainingRecordRemovalService removal;PracticeController(PracticeService s,TrainingRecordRemovalService removal){this.s=s;this.removal=removal;}
    @PostMapping("/practice-cases") Object create(@RequestBody JsonNode b){return ApiResponses.created(s.create(b));}
    @GetMapping("/practice-cases") Object list(@RequestParam(required=false)String cursor,@RequestParam(defaultValue="20")int limit,@RequestParam(required=false)String sourceId){return s.caseList(cursor,limit,sourceId);}
    @DeleteMapping("/practice-cases/{id}") Object delete(@PathVariable String id,@RequestBody JsonNode body){return removal.practice(id,body);}
    @GetMapping("/practice-cases/{id}") Object detail(@PathVariable String id){return s.getCase(id);}
    @GetMapping("/practice-cases/{id}/attempts") Object attempts(@PathVariable String id,@RequestParam(required=false)String cursor,@RequestParam(defaultValue="20")int limit){return s.attempts(id,cursor,limit);}
    @PostMapping("/practice-cases/{id}/attempts") Object attempt(@PathVariable String id,@RequestBody JsonNode b){return ApiResponses.created(s.attempt(id,b));}
    @GetMapping("/practice-attempts/{id}") Object attempt(@PathVariable String id){return s.getAttempt(id);}
    @PutMapping("/practice-attempts/{id}/draft") Object draft(@PathVariable String id,@RequestBody JsonNode b){return s.draft(id,b);}
    @PostMapping("/practice-attempts/{id}/submit") Object submit(@PathVariable String id,@RequestBody JsonNode b){return s.submit(id,b);}
    @PostMapping("/practice-comparisons") Object compare(@RequestBody JsonNode b){return ApiResponses.created(s.compare(b));}
    @GetMapping("/practice-comparisons/{id}") Object comparison(@PathVariable String id){return s.getComparison(id);}
    @GetMapping("/practice-comparisons") Object comparisons(@RequestParam(required=false)String cursor,@RequestParam(defaultValue="20")int limit,@RequestParam(required=false)String caseId){return s.comparisons(cursor,limit,caseId);}
}
