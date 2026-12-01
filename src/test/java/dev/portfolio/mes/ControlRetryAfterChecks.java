package dev.portfolio.mes;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Proxy;
import java.util.*;
/** Pure exception-advice contract regression. No HTTP server or database. */
public final class ControlRetryAfterChecks {
 static final List<String> checks=new ArrayList<>();
 static void ok(boolean value,String label){if(!value)throw new AssertionError(label);checks.add(label);}
 public static void main(String[] args){
  Map<String,Object> attributes=new HashMap<>();attributes.put("requestId","fixed-contract-request");
  HttpServletRequest request=(HttpServletRequest)Proxy.newProxyInstance(ControlRetryAfterChecks.class.getClassLoader(),new Class<?>[]{HttpServletRequest.class},(p,m,a)->{
   if(m.getName().equals("getAttribute"))return attributes.get(a[0]);
   if(m.getName().equals("setAttribute")){attributes.put(a[0].toString(),a[1]);return null;}
   return m.getReturnType()==boolean.class?false:m.getReturnType()==int.class?0:null;
  });
  var advice=new Errors();var limited=advice.response(429,"demo_rate_limited",request);
  ok(limited.getStatusCode().value()==429&&"60".equals(limited.getHeaders().getFirst("Retry-After")),"control429_has_bounded_retry_after");
  ok(Boundary.error("demo_rate_limited","fixed-contract-request").equals(limited.getBody()),"safe_error_body_and_request_id_unchanged");
  ok("demo_rate_limited".equals(attributes.get("safeErrorCode")),"safe_error_logging_code_preserved");
  for(int status:new int[]{403,409,503}){
   var other=advice.response(status,"fixed_error",request);
   ok(other.getStatusCode().value()==status&&other.getHeaders().getFirst("Retry-After")==null&&Boundary.error("fixed_error","fixed-contract-request").equals(other.getBody()),"non429_"+status+"_unchanged_no_retry_header");
  }
  var dispatched=advice.problem(new Problem(429,"demo_rate_limited"),request);
  ok(dispatched.getStatusCode().value()==429&&"60".equals(dispatched.getHeaders().getFirst("Retry-After")),"problem_advice_dispatch_uses_same_retry_contract");
  System.out.println("CONTROL_RETRY_AFTER_PURE_PASS "+checks.size()+" network0 database0");
 }
}
