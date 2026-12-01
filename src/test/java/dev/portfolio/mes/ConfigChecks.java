package dev.portfolio.mes;
import java.nio.file.*;
import java.util.*;
public final class ConfigChecks {
 public static void main(String[] args)throws Exception {
  if(args[0].equals("guard")){try{Guard.check();System.out.println("ACCEPT");}catch(Exception expected){System.out.println("REJECT");}return;}
  Path dir=Files.createTempDirectory("container-config-check-");int checks=0;
  try{
   for(String suffix:List.of("","\n","\r\n")){Path file=dir.resolve("valid"+checks);Files.writeString(file,"  preserve space  "+suffix);if(!RuntimeConfig.readFixed(file,100).equals("  preserve space  "))throw new AssertionError();checks++;}
   for(byte[] bytes:List.of(new byte[0],"two\n\n".getBytes(),"a\rb".getBytes(),new byte[]{(byte)0xc3,(byte)0x28},new byte[]{0})){Path file=dir.resolve("invalid"+checks);Files.write(file,bytes);boolean rejected=false;try{RuntimeConfig.readFixed(file,100);}catch(Exception expected){rejected=true;}if(!rejected)throw new AssertionError();checks++;}
   Path large=dir.resolve("large");Files.writeString(large,"a".repeat(101));boolean rejected=false;try{RuntimeConfig.readFixed(large,100);}catch(Exception expected){rejected=true;}if(!rejected)throw new AssertionError();checks++;
   rejected=false;try{RuntimeConfig.readFixed(dir.resolve("missing"),100);}catch(Exception expected){rejected=true;}if(!rejected)throw new AssertionError();checks++;
   System.out.println("FILE_CHECKS "+checks);
  }finally{try(var files=Files.list(dir)){for(Path file:files.toList())Files.delete(file);}Files.delete(dir);}
 }
}
