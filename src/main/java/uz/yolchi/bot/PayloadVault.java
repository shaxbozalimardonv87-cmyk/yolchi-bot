package uz.yolchi.bot;

import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;

/** Payload keys are separate from DB/WAL/backups. Key volume must NEVER be snapshotted. */
@Component
public class PayloadVault {
  private final Path root =
      Path.of(System.getenv().getOrDefault("YOLCHI_KEY_DIR", ".local/payload-keys"));
  private final SecureRandom random = new SecureRandom();

  public PayloadVault() {
    try {
      Files.createDirectories(root);
      Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
    } catch (Exception e) {
      throw new IllegalStateException("Payload key directory unavailable");
    }
  }

  public byte[] seal(UUID id, String text) {
    try {
      byte[] key;
      Path file = root.resolve(id.toString());
      if (Files.exists(file)) key = Files.readAllBytes(file);
      else {
        key = new byte[32];
        random.nextBytes(key);
        try (FileChannel channel =
            FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
          Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
          channel.write(ByteBuffer.wrap(key));
          channel.force(true);
        }
        syncDirectory();
      }
      byte[] iv = new byte[12];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
      cipher.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
      byte[] encrypted = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
      return ByteBuffer.allocate(12 + encrypted.length).put(iv).put(encrypted).array();
    } catch (Exception e) {
      throw new IllegalStateException("Payload encryption unavailable");
    }
  }

  public String open(UUID id, byte[] data) {
    if (data == null) return "";
    try {
      byte[] key = Files.readAllBytes(root.resolve(id.toString()));
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(
          Cipher.DECRYPT_MODE,
          new SecretKeySpec(key, "AES"),
          new GCMParameterSpec(128, Arrays.copyOfRange(data, 0, 12)));
      c.updateAAD(id.toString().getBytes(StandardCharsets.UTF_8));
      return new String(
          c.doFinal(Arrays.copyOfRange(data, 12, data.length)), StandardCharsets.UTF_8);
    } catch (Exception e) {
      throw new ApiError(503, "Xabar kaliti mavjud emas. Ombor holatini tekshiring");
    }
  }

  public void eraseAfterCommit(UUID id) {
    if (id == null) return;
    if (TransactionSynchronizationManager.isSynchronizationActive())
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            public void afterCommit() {
              erase(id);
            }
          });
    else erase(id);
  }

  private void erase(UUID id) {
    try {
      Files.deleteIfExists(root.resolve(id.toString()));
      syncDirectory();
    } catch (Exception e) {
      throw new IllegalStateException("Payload key removal failed");
    }
  }

  public void removeUnreferenced(Db db) {
    try (var files = Files.list(root)) {
      // One snapshot avoids a DB round trip for every retained customer/review key.
      Set<UUID> retained = new HashSet<>();
      for (var row : db.rows("select payload_key as key from messages where payload_key is not null"
          + " union all select payload_key from revisions union all select id from inbox where payload is not null"
          + " union all select payload_key from deliveries union all select payload_key from classification_samples")) retained.add((UUID) row.get("key"));
      // Leave room for the one-minute sweep interval within the five-minute orphan budget.
      InstantCutoff cutoff = new InstantCutoff(System.currentTimeMillis() - 180000);
      for (var iterator = files.iterator(); iterator.hasNext();) {
        Path file = iterator.next();
        UUID id;
        try {
          id = UUID.fromString(file.getFileName().toString());
        } catch (IllegalArgumentException ignored) {
          continue;
        }
        if (retained.contains(id)) continue;
        if (Files.getLastModifiedTime(file).toMillis() > cutoff.millis) continue;
        // Recheck only orphan candidates: a transaction may have committed after the snapshot.
        long references =
            db.count(
                "select (select count(*) from messages where payload_key=?)+(select count(*) from"
                    + " revisions where payload_key=?)+(select count(*) from classification_samples where payload_key=?)+(select count(*) from inbox where id=? and"
                    + " payload is not null)+(select count(*) from deliveries where payload_key=?)",
                id,
                id,
                id,
                id,
                id);
        if (references == 0) erase(id);
      }
    } catch (Exception e) {
      throw new IllegalStateException("Payload key cleanup failed");
    }
  }

  private record InstantCutoff(long millis) {}

  private void syncDirectory() throws Exception {
    try (FileChannel dir = FileChannel.open(root, StandardOpenOption.READ)) {
      dir.force(true);
    }
  }
}
