// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.SharedPreferences;

import com.limelight.binding.crypto.AndroidCryptoProvider;
import com.limelight.computers.IdentityManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class InstallTest {
    private Application app;
    private SharedPreferences car;

    @Before
    public void clean() throws Exception {
        app = RuntimeEnvironment.getApplication();
        car = new CarSettings(app).preferences();
        car.edit().clear().commit();
        KeyGenerator generator = KeyGenerator.getInstance("AES");
        SecretKey key = generator.generateKey();
        SecretToken.key = () -> key;        // Robolectric has no Android Keystore
    }

    @Test
    public void theIdIsFourCharactersAndStays() {
        String id = Install.id(app);
        assertTrue(id, id.matches("[0-9A-F]{4}"));
        assertEquals(id, Install.id(app));
        Install.start(app);
        assertEquals("NordJar " + id + " (phone)", Install.clientName());
        assertTrue(Install.firstLine(app), Install.firstLine(app).contains(", run 1, id=" + id + ", Android "));
    }

    @Test
    public void theTokenIsNotStoredAsPlainText() {
        SecretToken.write(car, "secret-token-1234");
        assertFalse(car.getAll().toString(), car.getAll().toString().contains("secret-token"));
        assertEquals("secret-token-1234", new CarSettings(app).remoteLogToken());
        SecretToken.write(car, "");
        assertEquals("", new CarSettings(app).remoteLogToken());
    }

    @Test
    public void aTokenOfAnOlderVersionIsEncryptedAtItsFirstUse() {
        car.edit().putString("remoteLogToken", "old-token-5678").commit();
        assertEquals("old-token-5678", new CarSettings(app).remoteLogToken());
        assertFalse(car.contains("remoteLogToken"));
        assertEquals("old-token-5678", new CarSettings(app).remoteLogToken());
    }

    @Test
    public void thePhoneTellsItsIdAndTheDetailedLog() {
        CarSettings settings = new CarSettings(app);
        String message = settings.message(false);
        assertTrue(message, message.contains("\nlog_detail=0\nphone_id=" + Install.id(app) + "\n"));
        car.edit().putBoolean("detailedLog", true).commit();
        assertTrue(settings.message(false).contains("\nlog_detail=1\n"));
    }

    /** The pairing with a PC is the identity in the files of the app. An update leaves each byte as it is. */
    @Test
    public void theLoginToThePcStaysAsItIs() throws Exception {
        String uid = new IdentityManager(app).getUniqueId();        // as the version before made it
        byte[] certificate = new AndroidCryptoProvider(app).getPemEncodedClientCertificate();
        Map<String, byte[]> before = files(app.getFilesDir());
        assertFalse(before.isEmpty());

        Install.start(app);
        Install.id(app);
        Install.clientName();
        Install.firstLine(app);
        new CarSettings(app).message(false);

        assertEquals(uid, new IdentityManager(app).getUniqueId());
        assertArrayEquals(certificate, new AndroidCryptoProvider(app).getPemEncodedClientCertificate());
        Map<String, byte[]> after = files(app.getFilesDir());
        assertEquals(before.keySet(), after.keySet());
        for (Map.Entry<String, byte[]> file : before.entrySet()) {
            assertArrayEquals(file.getKey(), file.getValue(), after.get(file.getKey()));
        }
    }

    private static Map<String, byte[]> files(File folder) throws Exception {
        Map<String, byte[]> all = new LinkedHashMap<>();
        for (File f : folder.listFiles()) {
            if (f.isFile()) {
                all.put(f.getName(), Files.readAllBytes(f.toPath()));
            }
        }
        return all;
    }
}
