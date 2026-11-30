package uz.yolchi.bot;

import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class FilterStatistics {
  private final Db db;
  public FilterStatistics(Db db) { this.db=db; }
  public Map<String,Object> summary() {
    String period=" where decided_at>=now()-interval '30 days'";
    var totals=db.one("""
      select count(*) as reviewed,
        count(*) filter(where final_category='CUSTOMER_REQUEST') as customers,
        count(*) filter(where final_category='DRIVER_OFFER') as drivers,
        count(*) filter(where final_category='ADVERTISEMENT') as advertisements,
        count(*) filter(where final_category='OTHER') as others,
        count(*) filter(where predicted_category='CUSTOMER_REQUEST') as audited_customers,
        count(*) filter(where predicted_category='CUSTOMER_REQUEST' and final_category<>'CUSTOMER_REQUEST') as false_customers,
        count(*) filter(where predicted_category is not null and predicted_category not in ('CUSTOMER_REQUEST','UNCERTAIN') and final_category='CUSTOMER_REQUEST') as missed_customers,
        count(*) filter(where predicted_category='UNCERTAIN' and final_category='CUSTOMER_REQUEST') as confirmed_uncertain_customers,
        count(*) filter(where predicted_category='UNCERTAIN' and final_category<>'CUSTOMER_REQUEST') as rejected_uncertain,
        count(*) filter(where predicted_category is null) as historical_unknown
      from filter_feedback
      """+period);
    var learning=db.one("""
      select (select count(*) from review_examples) as admin_examples,
        (select count(*) from gemini_learning_examples where created_at>=now()-interval '30 days') as gemini_examples,
        (select count(*) from (select signature from gemini_learning_examples where created_at>=now()-interval '30 days' group by signature having count(distinct category)=1 and count(distinct sender_fingerprint)>=3 and count(distinct source_fingerprint)>=2) t) as gemini_patterns,
        (select count(*) from messages where received_at>=now()-interval '30 days' and classification_reason='Gemini tasdiqlagan o‘xshash namunalardan') as gemini_applied
      """);
    return Map.of("days",30,"totals",totals,"learning",learning,
      "reasons",db.rows("select coalesce(predicted_reason,'Eski qaror: dastlabki sabab saqlanmagan') as reason,count(*) as count from filter_feedback"+period+" group by predicted_reason order by count(*) desc,reason limit 5"),
      "confusion",db.rows("select coalesce(predicted_category,'UNKNOWN') as predicted_category,final_category,count(*) as count from filter_feedback"+period+" group by predicted_category,final_category order by count(*) desc"));
  }
}
