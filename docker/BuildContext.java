import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Materialize an explicit frozen context into a new private local directory. No Docker execution. */
public final class BuildContext {
    public static void main(String[] args)throws Exception {
        if(args.length!=2)throw new IllegalArgumentException("source_root_and_new_directory_name_required");
        Path root=Path.of(args[0]).toRealPath();
        if(!args[1].matches("[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}"))throw new IllegalArgumentException("invalid_context_name");
        Path parent=root.resolve(".local/container-contexts");
        for(Path p=parent;p!=null;p=p.getParent())if(Files.isSymbolicLink(p))throw new IllegalArgumentException("symlink_rejected");
        Path target=parent.resolve(args[1]);if(Files.exists(target))throw new IllegalArgumentException("fresh_context_required");
        List<String> lines=Files.readAllLines(root.resolve("docker/context-files.sha256"),StandardCharsets.UTF_8);
        if(lines.isEmpty()||lines.size()>256)throw new IllegalArgumentException("context_limit");
        Map<Path,byte[]> files=new LinkedHashMap<>();long total=0;
        for(String line:lines){
            if(!line.matches("[0-9a-f]{64}  [A-Za-z0-9_./-]+"))throw new IllegalArgumentException("manifest_invalid");
            String name=line.substring(66);Path relative=Path.of(name);
            if(relative.isAbsolute()||name.contains("..")||name.startsWith(".")&&!Set.of(".dockerignore").contains(name))throw new IllegalArgumentException("manifest_path_rejected");
            Path source=root.resolve(relative).normalize();
            if(!source.startsWith(root)||!source.toRealPath().equals(source)||!Files.isRegularFile(source))throw new IllegalArgumentException("context_path_rejected");
            for(Path p=source;p!=null;p=p.getParent())if(Files.isSymbolicLink(p))throw new IllegalArgumentException("symlink_rejected");
            long length=Files.size(source);if(length>5*1024*1024||(total+=length)>50*1024*1024)throw new IllegalArgumentException("context_size_limit");
            byte[] bytes=Files.readAllBytes(source);if(bytes.length!=length||!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).equals(line.substring(0,64)))throw new IllegalArgumentException("context_hash_mismatch");
            if(files.put(relative,bytes)!=null)throw new IllegalArgumentException("duplicate_context_path");
        }
        Files.createDirectories(parent);Files.createDirectory(target);
        for(var file:files.entrySet()){Path out=target.resolve(file.getKey());Files.createDirectories(out.getParent());Files.write(out,file.getValue(),StandardOpenOption.CREATE_NEW);}
        System.out.println("FROZEN_CONTEXT_CREATED files="+files.size());
    }
}
