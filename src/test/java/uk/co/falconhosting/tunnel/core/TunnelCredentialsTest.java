package uk.co.falconhosting.tunnel.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TunnelCredentialsTest {

	@Test
	void savedAndReadBack(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("falcon-tunnel/credentials.json");
		assertEquals(TunnelCredentials.empty(), TunnelCredentials.load(file));
		TunnelCredentials saved = TunnelCredentials.empty().withAccount("signin", "Steve", TunnelConfig.DEFAULT_WEBSITE);
		saved.save(file);
		assertEquals(saved, TunnelCredentials.load(file));
		Files.writeString(file, "not json");
		assertEquals(TunnelCredentials.empty(), TunnelCredentials.load(file));
	}

	@Test
	void theSignInIsOnlyGivenBackToTheWebsiteThatIssuedIt() {
		TunnelCredentials credentials = TunnelCredentials.empty().withAccount("signin", "Steve", "https://falconhosting.co.uk");
		assertEquals("signin", credentials.accountFor("https://falconhosting.co.uk/"));
		assertEquals("", credentials.accountFor("https://evil.example"));
		assertEquals("", TunnelCredentials.empty().accountFor("https://falconhosting.co.uk"));
	}

	@Test
	void onlyTheOwnerCanReadTheFile(@TempDir Path dir) throws Exception {
		if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) return;
		Path file = dir.resolve("falcon-tunnel/credentials.json");
		TunnelCredentials.empty().withAccount("signin", "Steve", TunnelConfig.DEFAULT_WEBSITE).save(file);
		assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
	}

	@Test
	void theSignInPageMustBeOnTheWebsite() {
		assertTrue(TunnelAccount.sameOrigin("https://falconhosting.co.uk/billing/tunnels/link?code=AB", "https://falconhosting.co.uk"));
		assertFalse(TunnelAccount.sameOrigin("https://evil.example/link", "https://falconhosting.co.uk"));
		assertFalse(TunnelAccount.sameOrigin("http://falconhosting.co.uk/link", "https://falconhosting.co.uk"));
		assertFalse(TunnelAccount.sameOrigin("file:///etc/passwd", "https://falconhosting.co.uk"));
		assertFalse(TunnelAccount.sameOrigin("not a url", "https://falconhosting.co.uk"));
	}
}
