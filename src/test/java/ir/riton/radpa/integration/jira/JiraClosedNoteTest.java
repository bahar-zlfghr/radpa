package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;

class JiraClosedNoteTest {
  @Test void onlyTheExplicitClosurePathCanPostInternallyOnAClosedRequest() throws Exception {
    var json=new ObjectMapper();var posts=new CopyOnWriteArrayList<JsonNode>();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{try{
      String body;
      if(exchange.getRequestURI().getPath().endsWith("/issue/MAIN-1"))body="""
          {"id":"10001","key":"MAIN-1","fields":{"status":{"id":"99","statusCategory":{"key":"done"}},"project":{"projectTypeKey":"service_desk"}}}
          """;
      else if(exchange.getRequestMethod().equals("POST")){
        posts.add(json.readTree(exchange.getRequestBody()));body="{\"id\":\"77\",\"public\":false}";
      }else body=json.writeValueAsString(java.util.Map.of("start",0,"isLastPage",true,"values",posts));
      byte[] bytes=body.getBytes(StandardCharsets.UTF_8);exchange.getResponseHeaders().set("Content-Type","application/json");
      exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);
    }finally{exchange.close();}});server.start();
    try{
      var reader=new AtlassianJiraReader(new JiraProperties("atlassian","http://127.0.0.1:"+server.getAddress().getPort(),"",3,"project = MAIN","none","",""));
      assertThatThrownBy(()->reader.publishCustomerMessage("MAIN-1","public forbidden")).isNotNull();
      assertThatThrownBy(()->reader.publishReviewNote("MAIN-1","[automatic]","automatic forbidden")).isNotNull();
      assertThat(posts).isEmpty();
      reader.publishClosureNote("MAIN-1","10001","[closure]","Recorded human result");
      reader.publishClosureNote("MAIN-1","10001","[closure]","Recorded human result");
      assertThat(posts).singleElement().satisfies(p->assertThat(p.path("public").asBoolean()).isFalse());
      assertThatThrownBy(()->reader.publishClosureNote("MAIN-1","different","[different]","forbidden source")).isNotNull();
      assertThat(posts).hasSize(1);
    }finally{server.stop(0);}
  }
}
