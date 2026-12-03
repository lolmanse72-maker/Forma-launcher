package ua.dot.forma;

import static org.junit.Assert.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class MiniShellTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void createsReadsAppendsAndRemovesUserFiles() throws Exception {
        MiniShell sh = new MiniShell(folder.getRoot().toPath());
        assertEquals("", sh.run("mkdir demo"));
        assertEquals("", sh.run("cd demo"));
        assertEquals("/demo", sh.run("pwd"));
        assertEquals("", sh.run("echo 'Привет мир' > note.txt"));
        assertEquals("", sh.run("echo next >> note.txt"));
        assertEquals("Привет мир\nnext\n", sh.run("cat note.txt"));
        assertEquals("note.txt", sh.run("ls"));
        assertEquals("", sh.run("rm note.txt"));
        assertEquals("", sh.run("ls"));
    }
    @Test public void quotesRedirectCharactersAndKeepsHistoryBounded() throws Exception {
        MiniShell sh = new MiniShell(folder.getRoot().toPath());
        assertEquals(">", sh.run("echo '>'"));
        assertEquals(">>", sh.run("echo \">>\""));
        for (int i = 0; i < 110; i++) sh.run("echo " + i);
        assertEquals(100, sh.history().size());
    }
    @Test public void blocksFilesystemEscapeAndSymlinks() throws Exception {
        MiniShell sh = new MiniShell(folder.newFolder("shell").toPath());
        java.nio.file.Path external = folder.newFile("important").toPath();
        java.nio.file.Files.write(external, "untouched".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertFalse(sh.run("echo changed > ../important").isEmpty());
        java.nio.file.Files.createSymbolicLink(folder.getRoot().toPath().resolve("shell/link"), external);
        assertFalse(sh.run("echo changed > link").isEmpty());
        assertEquals("untouched", new String(java.nio.file.Files.readAllBytes(external), java.nio.charset.StandardCharsets.UTF_8));
    }
}
