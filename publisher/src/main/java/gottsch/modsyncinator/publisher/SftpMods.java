package gottsch.modsyncinator.publisher;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.HostKey;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchChangedHostKeyException;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.JSchUnknownHostKeyException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;
import gottsch.modsyncinator.core.sync.FileHashes;

import java.io.IOException;
import java.io.InputStream;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A mods folder read over SFTP. It only lists and reads files, and never stores the password.
 *
 * @author Mark Gottschling on 12/19/2026
 */
public final class SftpMods implements ServerMods, AutoCloseable {
    private static final int TIMEOUT_MILLIS = 20_000;

    private final Session session;
    private final ChannelSftp sftp;
    private final String folder;

    private SftpMods(Session session, ChannelSftp sftp, String folder) {
        this.session = session;
        this.sftp = sftp;
        this.folder = folder;
    }

    /**
     * Questions for the owner.
     *
     * @author Mark Gottschling on 12/19/2026
     */
    public interface Prompt {
        /** Asked the first time a server is seen. */
        boolean trusts(String host, String fingerprint);

        /** @return null to give up */
        String password(SftpAddress address);
    }

    /**
     * @param folder the mods folder, relative to where the login starts
     * @param knownHosts remembers the servers the owner trusts
     */
    public static SftpMods open(SftpAddress address, String folder, Path knownHosts, Prompt prompt)
            throws IOException {
        if (!Files.exists(knownHosts)) {
            Files.createDirectories(knownHosts.toAbsolutePath().getParent());
            Files.createFile(knownHosts);
        }
        Session session = null;
        try {
            JSch jsch = new JSch();
            jsch.setKnownHosts(knownHosts.toString());
            session = session(jsch, address, prompt);
            try {
                session.connect(TIMEOUT_MILLIS);
            } catch (JSchUnknownHostKeyException e) {
                HostKey key = session.getHostKey();
                if (!prompt.trusts(address.host(), key.getType() + " " + key.getFingerPrint(jsch))) {
                    throw new IOException("Stopped, because the server isn't trusted.", e);
                }
                jsch.getHostKeyRepository().add(key, null);
                session = session(jsch, address, prompt);
                session.connect(TIMEOUT_MILLIS);
            }
            ChannelSftp sftp = (ChannelSftp) session.openChannel("sftp");
            sftp.connect(TIMEOUT_MILLIS);
            return new SftpMods(session, sftp, folder);
        } catch (JSchException e) {
            if (session != null) {
                session.disconnect();
            }
            throw new IOException(explain(e, address, knownHosts), e);
        }
    }

    private static Session session(JSch jsch, SftpAddress address, Prompt prompt)
            throws JSchException {
        Session session = jsch.getSession(address.user(), address.host(), address.port());
        // The server has to prove who it is before the password is asked for or sent.
        session.setConfig("StrictHostKeyChecking", "yes");
        session.setConfig("PreferredAuthentications", "password,keyboard-interactive");
        session.setConfig("MaxAuthTries", "3");
        session.setUserInfo(new Login(address, prompt));
        return session;
    }

    private static String explain(JSchException e, SftpAddress address, Path knownHosts) {
        if (e instanceof JSchChangedHostKeyException) {
            return "The server's identity has changed since you last connected, so your password"
                    + " wasn't sent. Ask your host whether that's expected. If it is, remove the"
                    + " line for " + address.host() + " from " + knownHosts;
        }
        if (e.getMessage() != null && e.getMessage().startsWith("Auth cancel")) {
            return "Stopped, because no password was given.";
        }
        if (e.getMessage() != null && e.getMessage().startsWith("Auth fail")) {
            return "The server didn't accept that user name and password.";
        }
        if (e.getCause() instanceof UnknownHostException) {
            return "Can't find the server " + address.host();
        }
        return "Can't connect to " + address.host() + ":" + address.port() + ": " + e.getMessage();
    }

    @Override
    public Map<String, Long> sizes() throws IOException {
        try {
            Map<String, Long> sizes = new TreeMap<>();
            for (ChannelSftp.LsEntry entry : sftp.ls(folder)) {
                if (entry.getAttrs().isReg() && ServerMods.isJar(entry.getFilename())) {
                    sizes.put(entry.getFilename(), entry.getAttrs().getSize());
                }
            }
            return sizes;
        } catch (SftpException e) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) {
                throw new IOException("There is no folder \"" + folder + "\" on the server."
                        + " If it isn't a modded server, there is nothing to compare."
                        + " Otherwise set --remote-mods to the right one. The login starts with these"
                        + " folders: " + String.join(", ", foldersAtLogin()), e);
            }
            throw new IOException("Can't read the folder " + folder + ": " + e.getMessage(), e);
        }
    }

    private List<String> foldersAtLogin() throws IOException {
        try {
            return sftp.ls(".").stream().filter(entry -> entry.getAttrs().isDir())
                    .map(ChannelSftp.LsEntry::getFilename)
                    .filter(name -> !name.startsWith(".")).sorted().toList();
        } catch (SftpException e) {
            throw new IOException("Can't list the server's folders: " + e.getMessage(), e);
        }
    }

    @Override
    public String sha512(String fileName) throws IOException {
        // Wildcards in a path have to be escaped for JSch.
        String path = folder + "/" + fileName.replaceAll("[\\\\*?]", "\\\\$0");
        try (InputStream in = sftp.get(path)) {
            return FileHashes.sha512(in);
        } catch (SftpException e) {
            throw new IOException("Can't read " + fileName + ": " + e.getMessage(), e);
        }
    }

    @Override
    public void close() {
        sftp.disconnect();
        session.disconnect();
    }

    /**
     * Passes the login questions on.
     *
     * @author Mark Gottschling on 12/19/2026
     */
    private static final class Login implements UserInfo, UIKeyboardInteractive {
        private final SftpAddress address;
        private final Prompt prompt;
        private String password;

        private Login(SftpAddress address, Prompt prompt) {
            this.address = address;
            this.prompt = prompt;
        }

        @Override
        public boolean promptPassword(String message) {
            password = prompt.password(address);
            return password != null;
        }

        @Override
        public String getPassword() {
            return password;
        }

        @Override
        public String[] promptKeyboardInteractive(String destination, String name,
                String instruction, String[] questions, boolean[] echo) {
            // Only answers a plain password question, not a one-time code or anything else.
            if (questions.length == 1 && !echo[0]) {
                return promptPassword(questions[0]) ? new String[] {password} : null;
            }
            return questions.length == 0 ? new String[0] : null;
        }

        @Override
        public String getPassphrase() {
            return null;
        }

        @Override
        public boolean promptPassphrase(String message) {
            return false;
        }

        @Override
        public boolean promptYesNo(String message) {
            return false;
        }

        @Override
        public void showMessage(String message) {
            // Login banners aren't useful here.
        }
    }
}
