package com.axity.testevidence.service.evidence;

import com.axity.testevidence.commons.evidence.EvidenceFailure;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;
import jakarta.annotation.PreDestroy;

/** Exclusive process owner. The operator must also exclude external filesystem writers. */
@Component
@org.springframework.context.annotation.Profile({"req004","req005integration","req006authenticated"})
public class EvidenceStorage implements AutoCloseable {
  private final Path root, staging, files;
  private FileChannel lockChannel;
  private FileLock lock;
  public record Staged(String key,long size,String sha256) { }

  public EvidenceStorage(EvidenceStorageProperties properties) throws IOException {
    root=properties.root().normalize();
    if (!root.isAbsolute() || root.startsWith(Path.of(System.getProperty("user.dir")).toAbsolutePath()))
      throw new IOException("STORAGE_ROOT_MUST_BE_EXTERNAL_ABSOLUTE");
    safeDirectory(root); // Root must already exist; never adopt/create an implicit workspace root.
    staging=root.resolve("staging"); files=root.resolve("files");
    try {
      Path lockPath=root.resolve(".req004.lock");
      if (Files.exists(lockPath,LinkOption.NOFOLLOW_LINKS)) safeFile(lockPath);
      lockChannel=FileChannel.open(lockPath,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
      lock=lockChannel.tryLock();
      if (lock==null) throw new IOException("STORAGE_ALREADY_LOCKED");
      makeDirectory(staging); makeDirectory(files);
      makeDirectory(root.resolve("multipart"));
    } catch (IOException | RuntimeException ex) { close(); throw new IOException("STORAGE_INITIALIZATION_FAILED"); }
  }

  private static void makeDirectory(Path path) throws IOException {
    try { Files.createDirectory(path); } catch(FileAlreadyExistsException ex) { /* Validate below. */ }
    safeDirectory(path);
  }
  private static void safeDirectory(Path path) throws IOException {
    for(Path p=path;p!=null;p=p.getParent()) {
      var a=Files.readAttributes(p,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
      if (!a.isDirectory() || a.isSymbolicLink() || a.isOther()
          || !p.toRealPath().equals(p.toRealPath(LinkOption.NOFOLLOW_LINKS)))
        throw new IOException("UNSAFE_STORAGE_DIRECTORY");
    }
  }
  private static void safeFile(Path path) throws IOException {
    var a=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
    if (!a.isRegularFile() || a.isSymbolicLink() || a.isOther()) throw new IOException("UNSAFE_STORAGE_FILE");
  }
  private Path path(Path parent,String key) throws IOException {
    if (!key.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.png"))
      throw new IOException("UNSAFE_STORAGE_KEY");
    safeDirectory(parent);
    Path result=parent.resolve(key);
    if (!result.getParent().equals(parent)) throw new IOException("UNSAFE_STORAGE_KEY");
    return result;
  }

  public Staged stage(InputStream input) throws IOException {
    String key=UUID.randomUUID()+".png";
    Path target=path(staging,key);
    long size=0;
    MessageDigest digest=digest();
    boolean owned=false;
    try {
      try(var channel=FileChannel.open(target,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)) {
        owned=true;
        byte[] buffer=new byte[8192]; int n;
        while((n=input.read(buffer))!=-1) {
          size+=n;
          if(size>PngValidator.MAX_BYTES) throw new EvidenceFailure(413);
          digest.update(buffer,0,n);
          ByteBuffer bytes=ByteBuffer.wrap(buffer,0,n);
          while(bytes.hasRemaining()) channel.write(bytes);
        }
        channel.force(true);
      }
      PngValidator.validate(read(target));
      return new Staged(key,size,HexFormat.of().formatHex(digest.digest()));
    } catch(IOException | RuntimeException ex) {
      // No metadata can reference this key yet. Only remove the file created by this call.
      try { if(owned) Files.deleteIfExists(target); }
      catch(IOException cleanup) { ex.addSuppressed(cleanup); }
      throw ex;
    }
  }

  public void publish(Staged staged) throws IOException {
    Path source=path(staging,staged.key()), target=path(files,staged.key());
    safeFile(source);
    if(Files.exists(target,LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException("FINAL_EXISTS");
    // No fallback: atomic move support is a prerequisite. Lock + exclusive root + random keys
    // make the existence check safe against other service threads/processes; no replacement option.
    Files.move(source,target,StandardCopyOption.ATOMIC_MOVE);
  }
  public byte[] verified(Staged expected,boolean staged) throws IOException {
    byte[] bytes=read(path(staged?staging:files,expected.key()));
    if(bytes.length!=expected.size() || !hash(bytes).equals(expected.sha256())) throw new ContentIntegrityException();
    PngValidator.validate(bytes);
    return bytes;
  }
  public boolean exists(String key,boolean staged) throws IOException {
    return Files.exists(path(staged?staging:files,key),LinkOption.NOFOLLOW_LINKS);
  }
  public void discardUnreferenced(Staged staged) throws IOException { Files.deleteIfExists(path(staging,staged.key())); }
  public long inventory(Predicate<String> referenced) throws IOException {
    long count=0;
    for(Path directory:new Path[]{staging,files}) {
      safeDirectory(directory);
      try(var stream=Files.newDirectoryStream(directory)) {
        for(Path entry:stream) if(!referenced.test(entry.getFileName().toString())) count++;
      }
    }
    return count;
  }
  private static byte[] read(Path path) throws IOException {
    safeFile(path);
    try(var input=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) {
      byte[] bytes=input.readNBytes(PngValidator.MAX_BYTES+1);
      if(bytes.length>PngValidator.MAX_BYTES) throw new ContentIntegrityException();
      return bytes;
    }
  }
  public static String hash(byte[] bytes) { return HexFormat.of().formatHex(digest().digest(bytes)); }
  private static MessageDigest digest() {
    try { return MessageDigest.getInstance("SHA-256"); }
    catch(java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA256_UNAVAILABLE"); }
  }
  @PreDestroy @Override public void close() throws IOException {
    try { if(lock!=null && lock.isValid()) lock.release(); }
    finally { if(lockChannel!=null) lockChannel.close(); }
  }
}
