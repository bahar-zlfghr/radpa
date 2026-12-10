package ir.riton.radpa.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.Knowledge;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.persistence.KnowledgeRepository;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class JiraClosureReviews {
  public record Item(String id,String label,boolean required) {}
  public record Template(long version,List<Item> items) {}
  public record Answers(Map<String,Boolean> checks,String problemSummary,String cause,String solution) {}
  public record Review(String id,String issueId,String issueKey,int cycle,String owner,long version,
      long templateVersion,List<Item> items,Answers answers,String state) {}
  private final JdbcTemplate db;private final ObjectMapper json;private final KnowledgeRepository knowledge;
  public JiraClosureReviews(JdbcTemplate db,ObjectMapper json,KnowledgeRepository knowledge){this.db=db;this.json=json;this.knowledge=knowledge;}

  public Template template(){
    var rows=db.query("SELECT version,items FROM jira_closure_templates ORDER BY version DESC LIMIT 1",
        (row,index)->new Template(row.getLong(1),items(row.getString(2))));
    return rows.isEmpty()?new Template(1,List.of(
        new Item("resolutionRecorded","اقدام انجام‌شده در نتیجه ثبت شده است.",true),
        new Item("evidenceReviewed","شواهد و سوابق مرتبط بررسی شده‌اند.",true),
        new Item("reuseReviewed","شرایط استفادهٔ دوباره از نتیجه بررسی شده است.",true))):rows.getFirst();
  }
  @Transactional public Template saveTemplate(String actor,long expectedVersion,List<Item> items){
    if(template().version()!=expectedVersion)throw conflict("قالب تغییر کرده است؛ دوباره آن را بخوانید.");
    if(items==null || items.isEmpty() || items.size()>20 || items.stream().anyMatch(i->i==null || i.id()==null
        || !i.id().matches("[a-zA-Z][a-zA-Z0-9_]{0,39}") || i.label()==null || i.label().isBlank() || i.label().length()>200)
        || items.stream().map(Item::id).distinct().count()!=items.size())throw new IllegalArgumentException("اقلام چک‌لیست معتبر نیستند.");
    db.update("INSERT INTO jira_closure_templates(version,items,created_by) VALUES (?,?,?)",expectedVersion+1,write(items),actor);
    return new Template(expectedVersion+1,List.copyOf(items));
  }

  /** Called inside serialized intake. Initial closed history is not treated as a fresh closure. */
  @Transactional public void observe(IntakeIssue issue,Ticket local){
    var previous=db.queryForList("SELECT is_closed,cycle FROM jira_issue_lifecycle WHERE issue_id=?",issue.id());
    if(previous.isEmpty()){
      db.update("INSERT INTO jira_issue_lifecycle(issue_id,issue_key,is_closed,cycle) VALUES (?,?,?,0)",issue.id(),issue.summary().key(),issue.closed());
      return;
    }
    Object oldState=previous.getFirst().get("is_closed");
    boolean wasClosed=oldState instanceof Boolean b ? b : ((Number)oldState).intValue()!=0;
    if(wasClosed==issue.closed())return;
    int cycle=((Number)previous.getFirst().get("cycle")).intValue()+(issue.closed()?1:0);
    db.update("UPDATE jira_issue_lifecycle SET is_closed=?,cycle=? WHERE issue_id=?",issue.closed(),cycle,issue.id());
    if(!issue.closed()){
      db.update("UPDATE jira_closure_reviews SET state='REOPENED',version=version+1 WHERE issue_id=? AND state IN ('PENDING','DRAFT')",issue.id());
      return;
    }
    var template=template();
    db.update("""
        INSERT INTO jira_closure_reviews(id,issue_id,issue_key,cycle,owner,template_version,items,answers,state,updated_at)
        VALUES (?,?,?,?,?,?,?,?,'PENDING',?)
        """,UUID.randomUUID().toString(),issue.id(),issue.summary().key(),cycle,local==null?null:local.handledBy,
        template.version(),write(template.items()),write(new Answers(Map.of(),"","","")),System.currentTimeMillis());
  }
  public List<Review> list(String username) { return list(username, 0); }
  public List<Review> list(String username, int offset) {
    if (offset < 0) throw new IllegalArgumentException("شمارهٔ صفحه معتبر نیست.");
    return db.query("SELECT * FROM jira_closure_reviews WHERE owner=? OR owner IS NULL ORDER BY updated_at DESC,id LIMIT 100 OFFSET ?",
        this::mapReview, username, offset);
  }
  public List<Review> pending(String username) {
    return db.query("SELECT * FROM jira_closure_reviews WHERE owner=? AND state IN ('PENDING','DRAFT') ORDER BY updated_at,id LIMIT 100",
        this::mapReview, username);
  }
  public Review get(String username, String id) {
    return db.query("SELECT * FROM jira_closure_reviews WHERE id=? AND (owner=? OR owner IS NULL)",
        this::mapReview, id, username).stream().findFirst()
        .orElseThrow(() -> conflict("چک‌لیست پیدا نشد یا متعلق به کارشناس دیگری است."));
  }
  private Review mapReview(java.sql.ResultSet row, int index) throws java.sql.SQLException {
    return new Review(row.getString("id"), row.getString("issue_id"), row.getString("issue_key"), row.getInt("cycle"), row.getString("owner"),
        row.getLong("version"), row.getLong("template_version"), items(row.getString("items")), answers(row.getString("answers")), row.getString("state"));
  }
  @Transactional public Review claim(String username,String id,long version){
    if(db.update("UPDATE jira_closure_reviews SET owner=?,version=version+1 WHERE id=? AND version=? AND owner IS NULL AND state='PENDING'",username,id,version)!=1)
      throw conflict("چک‌لیست قبلاً واگذار شده یا تغییر کرده است.");
    return get(username,id);
  }
  @Transactional public Review draft(String username,String id,long version,Answers answers){
    var review=get(username,id);requireOwner(username,review);validate(review,answers,false);
    if(db.update("UPDATE jira_closure_reviews SET answers=?,state='DRAFT',version=version+1,updated_at=? WHERE id=? AND version=? AND owner=? AND state IN ('PENDING','DRAFT')",
        write(answers),System.currentTimeMillis(),id,version,username)!=1)throw conflict("چک‌لیست تغییر کرده یا تیکت بازگشایی شده است.");
    return get(username,id);
  }
  @Transactional public Review submit(String username,String id,long version,Answers answers,IntakeIssue live){
    var review=get(username,id);requireOwner(username,review);validate(review,answers,true);
    if(!live.closed() || !review.issueId().equals(live.id()) || !currentCycle(review))throw conflict("تیکت باز است یا دورهٔ بسته‌شدن تغییر کرده است.");
    if(db.update("UPDATE jira_closure_reviews SET answers=?,state='SUBMITTED',submitted_by=?,version=version+1,updated_at=? "
        +"WHERE id=? AND version=? AND owner=? AND state IN ('PENDING','DRAFT')",write(answers),username,System.currentTimeMillis(),id,version,username)!=1)
      throw conflict("نسخهٔ چک‌لیست قدیمی است.");
    String knowledgeId=UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)).toString();
    if(!knowledge.existsById(knowledgeId)){
      var k=new Knowledge();k.id=knowledgeId;k.title=answers.problemSummary().substring(0,Math.min(180,answers.problemSummary().length()));
      k.problem=answers.problemSummary();k.cause=answers.cause();k.solution=answers.solution();k.module=live.summary().product().substring(0,Math.min(100,live.summary().product().length()));
      k.source=review.issueKey()+" · نتیجهٔ کارشناس در چک‌لیست دورهٔ "+review.cycle();
      k.sourceQuote="مسئله: "+answers.problemSummary()+"؛ اقدام ثبت‌شده: "+answers.solution()
          +(answers.cause().isBlank()?"":"؛ علت ثبت‌شده: "+answers.cause());
      k.verified=false; // Recorded resolution is retrievable; reusable automation rules need knowledge review.
      k.createdAt=System.currentTimeMillis();knowledge.save(k);
    }
    return get(username,id);
  }
  public Review publish(AtlassianJiraReader jira,String username,String id){
    var r=get(username,id);requireOwner(username,r);
    if("PUBLISHED".equals(r.state()))return r;
    if(!Set.of("SUBMITTED","PUBLISHING").contains(r.state()) || !currentCycle(r))throw conflict("نتیجهٔ ثبت‌شدهٔ همین دوره لازم است.");
    String marker="[RADPA-CLOSURE:v1:"+id+"]";
    jira.requireClosedForReview(r.issueKey(),r.issueId());
    if("PUBLISHING".equals(r.state())){
      if(!jira.hasInternalNote(r.issueKey(),marker))throw conflict("نتیجهٔ انتشار هنوز مشخص نیست؛ بدون ارسال دوباره، بعداً تطبیق دهید.");
    }else{
      if(db.update("UPDATE jira_closure_reviews SET state='PUBLISHING',version=version+1 WHERE id=? AND state='SUBMITTED'",id)!=1)
        throw conflict("انتشار در حال انجام است.");
      try{jira.publishClosureNote(r.issueKey(),r.issueId(),marker,render(r,username));}
      catch(ResponseStatusException failure){
        if(failure.getStatusCode().is4xxClientError() && failure.getStatusCode().value()!=408)db.update("UPDATE jira_closure_reviews SET state='SUBMITTED' WHERE id=? AND state='PUBLISHING'",id);
        throw failure;
      }
    }
    db.update("UPDATE jira_closure_reviews SET state='PUBLISHED',version=version+1 WHERE id=? AND state='PUBLISHING'",id);
    return get(username,id);
  }
  private boolean currentCycle(Review r){return Boolean.TRUE.equals(db.queryForObject("SELECT COUNT(*)>0 FROM jira_issue_lifecycle WHERE issue_id=? AND cycle=? AND is_closed=TRUE",Boolean.class,r.issueId(),r.cycle()));}
  private void requireOwner(String user,Review r){if(!user.equals(r.owner()))throw conflict("ابتدا مسئولیت این چک‌لیست را بپذیرید.");}
  private void validate(Review r,Answers a,boolean finalizing){
    if(a==null || a.checks()==null || a.problemSummary()==null || a.cause()==null || a.solution()==null
        || a.problemSummary().length()>500 || a.cause().length()>3000 || a.solution().length()>6000
        || a.checks().keySet().stream().anyMatch(k->r.items().stream().noneMatch(i->i.id().equals(k))))throw new IllegalArgumentException("مقادیر چک‌لیست معتبر نیستند.");
    if(finalizing && (a.problemSummary().strip().length()<10 || a.solution().isBlank()
        || r.items().stream().filter(Item::required).anyMatch(i->!Boolean.TRUE.equals(a.checks().get(i.id())))))
      throw new IllegalArgumentException("شرح مسئله، اقدام انجام‌شده و گزینه‌های الزامی را تکمیل کنید؛ علت نامعلوم می‌تواند خالی بماند.");
  }
  private String render(Review r,String actor){return "نتیجهٔ رسیدگی ردپا\nنسخهٔ قالب: "+r.templateVersion()+" · دورهٔ بسته‌شدن: "+r.cycle()
      +"\nثبت‌کننده: "+actor+"\nمسئله: "+r.answers().problemSummary()+"\nعلت ثبت‌شده: "+(r.answers().cause().isBlank()?"ثبت نشده":r.answers().cause())
      +"\nاقدام انجام‌شده: "+r.answers().solution()+"\nبررسی‌ها:\n"+String.join("\n",r.items().stream().map(i->
          (Boolean.TRUE.equals(r.answers().checks().get(i.id()))?"✓ ":"— ")+i.label()).toList());}
  private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
  private List<Item> items(String text){try{return json.readValue(text,new TypeReference<List<Item>>(){});}catch(Exception e){throw new IllegalStateException(e);}}
  private Answers answers(String text){try{return json.readValue(text,Answers.class);}catch(Exception e){throw new IllegalStateException(e);}}
  private ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
}
