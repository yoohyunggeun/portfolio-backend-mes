package dev.portfolio.mes;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import java.io.*;
import java.util.*;

@Component
class Boundary extends OncePerRequestFilter {
    final MesService service;final ObjectMapper json;final DemoService demo;final DemoBootstrap bootstrap;
    Boundary(MesService service,ObjectMapper json,DemoService demo,DemoBootstrap bootstrap){this.service=service;this.json=json;this.demo=demo;this.bootstrap=bootstrap;}
    static Map<String,Object> error(String code,String id){return Map.of("error",Map.of("code",code,"requestId",id));}
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
        String id=UUID.randomUUID().toString();long start=System.nanoTime();req.setAttribute("requestId",id);
        res.setHeader("X-Request-Id",id);res.setHeader("Cache-Control","private, no-store");res.setHeader("X-Content-Type-Options","nosniff");res.setHeader("Referrer-Policy","no-referrer");
        try{
            String path=req.getRequestURI();if(!path.startsWith("/api/v1/demo/")&&!path.equals("/health/live")&&!path.equals("/health/ready"))bootstrap.authorize(req);if(!path.startsWith("/api/v1/demo/")&&!path.equals("/health/live")&&!path.equals("/health/ready"))req.setAttribute("actor",service.authenticate(req.getHeader("Authorization")));
            byte[] bytes=req.getInputStream().readNBytes(16385);if(bytes.length>16384)throw new Problem(413,"body_too_large");
            if(req.getParameterMap().values().stream().anyMatch(v->v.length!=1))throw Problem.bad();
            var wrapped=new HttpServletRequestWrapper(req){@Override public ServletInputStream getInputStream(){var input=new ByteArrayInputStream(bytes);return new ServletInputStream(){public int read(){return input.read();}public boolean isFinished(){return input.available()==0;}public boolean isReady(){return true;}public void setReadListener(ReadListener l){throw new UnsupportedOperationException();}};}@Override public BufferedReader getReader(){return new BufferedReader(new InputStreamReader(getInputStream(),java.nio.charset.StandardCharsets.UTF_8));}};
            DemoService.Lease lease=path.startsWith("/api/v1/demo/")?null:demo.enter(req.getHeader("Authorization"),req.getMethod(),path,bytes,req.getHeader("If-Match"),req.getHeader("Idempotency-Key"));
            try{if(lease!=null&&lease.write()){var buffered=new org.springframework.web.util.ContentCachingResponseWrapper(res);try{demo.fencedWrite(lease,buffered,()->chain.doFilter(wrapped,buffered));buffered.copyBodyToResponse();}catch(Exception failure){buffered.resetBuffer();res.setHeader("ETag",null);throw failure;}}else chain.doFilter(wrapped,res);}finally{demo.leave(lease);}
        }catch(Problem p){req.setAttribute("safeErrorCode",p.code);send(res,p.status,p.code,id);}catch(DataAccessException e){req.setAttribute("safeErrorCode","database_unavailable");send(res,503,"database_unavailable",id);}catch(org.springframework.transaction.TransactionException e){req.setAttribute("safeErrorCode","outcome_unknown");send(res,503,"outcome_unknown",id);}catch(Exception e){req.setAttribute("safeErrorCode","internal_error");send(res,500,"internal_error",id);}
        finally{
            Object template=req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);String route=template==null?"unmatched":template.toString();
            // Only server-generated/template values; never user URL/query/body/exception text.
            var log=new LinkedHashMap<String,Object>();log.put("timestampUtc",java.time.Instant.now().toString());log.put("level",res.getStatus()>=500?"ERROR":"INFO");log.put("event","http_completed");log.put("service","mes-api");log.put("version","0.1.0");log.put("requestId",id);log.put("routeTemplate",route);log.put("method",Set.of("GET","POST","PATCH","HEAD","DELETE","PUT","OPTIONS").contains(req.getMethod())?req.getMethod():"OTHER");log.put("status",res.getStatus());log.put("durationMs",(System.nanoTime()-start)/1000000);log.put("errorCode",Objects.toString(req.getAttribute("safeErrorCode"),"none"));System.out.println(json.writeValueAsString(log));
        }
    }
    void send(HttpServletResponse r,int status,String code,String id)throws IOException{if(r.isCommitted())return;if(status==429)r.setHeader("Retry-After","60");r.setStatus(status);r.setContentType("application/json");json.writeValue(r.getOutputStream(),error(code,id));}
}

@RestControllerAdvice
class Errors {
    ResponseEntity<?> response(int status,String code,HttpServletRequest r){r.setAttribute("safeErrorCode",code);var result=ResponseEntity.status(status);if(status==429)result.header("Retry-After","60");return result.body(Boundary.error(code,(String)r.getAttribute("requestId")));}
    @ExceptionHandler(Problem.class) ResponseEntity<?> problem(Problem p,HttpServletRequest r){return response(p.status,p.code,r);}
    @ExceptionHandler(DataAccessException.class) ResponseEntity<?> db(HttpServletRequest r){return response(503,"database_unavailable",r);}
    @ExceptionHandler(Exception.class) ResponseEntity<?> other(Exception e,HttpServletRequest r){
        if(e instanceof org.springframework.transaction.TransactionException)return response(503,"outcome_unknown",r);
        if(e instanceof org.springframework.web.HttpRequestMethodNotSupportedException)return response(405,"method_not_allowed",r);
        if(e instanceof org.springframework.web.servlet.resource.NoResourceFoundException)return response(404,"not_found",r);
        if(e instanceof org.springframework.web.HttpMediaTypeNotSupportedException)return response(415,"unsupported_media_type",r);
        if(e instanceof org.springframework.http.converter.HttpMessageNotReadableException || e instanceof org.springframework.web.bind.ServletRequestBindingException || e instanceof org.springframework.web.method.annotation.MethodArgumentTypeMismatchException)return response(400,"invalid_input",r);
        return response(500,"internal_error",r);
    }
}
