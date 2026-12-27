package cn.interview.client.training;

/** 专项训练的固定任务，不接受客户端指定任务名。 */
public enum ModelTask {
    PRACTICE_EVALUATOR, PRACTICE_PAIR_EVALUATOR, STORY_DRAFTER, PROJECT_GAP_QUESTION, REVIEW_GAP_QUESTION;
    String file(){return name().toLowerCase(java.util.Locale.ROOT);}
    int tokens(){return (this==PROJECT_GAP_QUESTION||this==REVIEW_GAP_QUESTION)?1200:this==PRACTICE_PAIR_EVALUATOR?6500:4500;}
}
