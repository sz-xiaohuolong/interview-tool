package cn.interview.service.training;

import cn.interview.common.ContentHash;
import cn.interview.common.CreationResult;
import cn.interview.exception.RecoveryException;
import cn.interview.mapper.TrainingStore;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import org.springframework.stereotype.Service;

import static cn.interview.common.Models.*;

@Service
public class ReviewService {
    final TrainingStore db; final OperationService ops;
    ReviewService(TrainingStore db, OperationService ops) {
        this.db = db; this.ops = ops;
    }
    public ObjectNode preview(String sessionId) {
        db.enabled();var session=db.database().session(sessionId);
        if(!session.path("status").asText().equals("COMPLETED")||!session.path("reportStatus").asText().equals("READY"))
            throw RecoveryException.conflict("V2_SOURCE_NOT_READY","请先完成面试并生成报告，再整理复习项。");
        var report=db.database().report(sessionId);var result=db.object().put("sessionId",sessionId).put("reportHash",db.hash(report));
        var items=result.putArray("items");
        for(JsonNode question:report.path("questions")) {
            int index=question.path("questionIndex").asInt(-1);if(index<0)throw RecoveryException.invalid("旧报告的题目编号缺失，无法导入");
            var dialogue=db.array();boolean answered=false;
            for(JsonNode m:session.path("messages")) if(m.path("questionIndex").asInt(-1)==index) {
                dialogue.add(m.deepCopy());if(m.path("role").asText().equals("USER"))answered=true;
            }
            if(!answered)continue;
            var item=db.object().put("sourceSessionId",sessionId).put("questionIndex",index).put("question",question.path("question").asText())
                    .put("sourcePrecision","QUESTION_ONLY").put("sourceLimit","旧报告仅有整题依据，不能视为逐条精确归因")
                    .put("role",session.path("role").asText()).put("level",session.path("level").asText()).put("mock",session.path("mock").asBoolean())
                    .put("reportHash",result.path("reportHash").asText());
            item.set("dialogue",dialogue);item.set("sourceReport",question.deepCopy());item.putArray("skillIds");
            var findings=item.putArray("findings");
            for(String kind:List.of("incorrect","missing","uncertain")) {
                if(!question.path(kind).isArray())throw RecoveryException.invalid("旧报告缺少分类，请查看原报告；没有补造结论");
                int position=0;
                for(JsonNode text:question.path(kind)) {
                    if(!text.isTextual()||text.asText().isBlank())throw RecoveryException.invalid("报告结论格式不完整，无法导入");
                    String key=result.path("reportHash").asText()+"|"+index+"|"+kind+"|"+position+++"|"+text.asText();
                    findings.addObject().put("id",ContentHash.sha(key)).put("kind",kind).put("text",text.asText()).put("confirmed",false).put("disputed",false);
                }
            }
            boolean existing=db.reviewItemCount(sessionId,index)>0;
            if(!findings.isEmpty()||existing)items.add(item);
        }
        return result;
    }
    public CreationResult importReport(JsonNode body) {
        return ops.create("REVIEW_IMPORT","LOCAL_USER",body,()->{
            String session=required(body,"sessionId",100);var preview=preview(session);
            if(!required(body,"expectedReportHash",100).equals(preview.path("reportHash").asText()))
                throw RecoveryException.conflict("V2_SOURCE_CHANGED","报告已更新，请重新查看候选后导入。");
            var result=db.object();var items=result.putArray("items");
            for(JsonNode source:preview.path("items")) {
                var ids=db.reviewItemIds(session,source.path("questionIndex").asInt());
                if(ids.isEmpty()) {
                    var item=((ObjectNode)source).deepCopy().put("status","PENDING_CONFIRMATION");item.putNull("nextReviewAt");item.putArray("sourceVersions");
                    items.add(db.insert("v2_review_items",item));
                } else {
                    var current=db.getStored("v2_review_items",ids.getFirst());
                    if(current.hasNonNull("deletedAt"))continue;
                    if(!current.path("reportHash").asText().equals(source.path("reportHash").asText())) {
                        var prior=current.deepCopy();prior.remove("sourceVersions");((ArrayNode)current.path("sourceVersions")).add(prior);
                        current.setAll((ObjectNode)source);current.put("confirmationPending",true);
                        if(!current.path("status").asText().equals("ARCHIVED"))current.put("status","PENDING_CONFIRMATION");
                        current.putNull("nextReviewAt");db.save("v2_review_items",current,current.path("revision").asInt());
                    }
                    items.add(current);
                }
            }
            return result;
        });
    }
    public ObjectNode list(String cursor,int limit,String status) {
        var out=db.reviewPage(cursor,limit,status);
        for(JsonNode n:out.path("items")) {var item=(ObjectNode)n;item.remove(List.of("dialogue","sourceReport","sourceVersions","lastEvidence","evidenceHistory"));}
        return out;
    }
    public ObjectNode source(String sessionId,int questionIndex) {db.enabled();var ids=db.reviewItemIds(sessionId,questionIndex).stream().filter(id->!db.getStored("v2_review_items",id).hasNonNull("deletedAt")).toList();var out=db.object();if(ids.isEmpty())out.putNull("id");else out.put("id",ids.getFirst());return out;}
    public ObjectNode get(String id) {return db.get("v2_review_items",id);}
    public ObjectNode operation(String id) {return ops.safe(id);}
}
