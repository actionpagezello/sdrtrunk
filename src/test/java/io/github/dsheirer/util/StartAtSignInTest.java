package io.github.dsheirer.util;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (ap-3): the start at sign-in switch - reading the Windows Run entry and telling whose it is
 */
public class StartAtSignInTest
{
    private static final String QUERY = "\r\nHKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run\r\n" +
        "    OneDrive    REG_SZ    \"C:\\Program Files\\Microsoft OneDrive\\OneDrive.exe\" /background\r\n" +
        "    SDRTrunk    REG_SZ    \"C:\\SDRTrunk\\sdr-trunk-windows-x86_64-v1.1.0-ap-3\\bin\\sdr-trunk.bat\"\r\n\r\n";

    @Test
    public void readsTheCommandOfTheEntry()
    {
        assertEquals("\"C:\\SDRTrunk\\sdr-trunk-windows-x86_64-v1.1.0-ap-3\\bin\\sdr-trunk.bat\"",
            StartAtSignIn.parse(QUERY));
        assertNull(StartAtSignIn.parse("ERROR: The system was unable to find the specified registry key or value."));
        assertNull(StartAtSignIn.parse(null));
    }

    @Test
    public void theSwitchIsOnOnlyForThisInstallation()
    {
        String command = StartAtSignIn.parse(QUERY);
        assertTrue(StartAtSignIn.isFor(command,
            Path.of("C:\\SDRTrunk\\sdr-trunk-windows-x86_64-v1.1.0-ap-3\\bin\\sdr-trunk.bat")));
        assertTrue(StartAtSignIn.isFor(command,
            Path.of("c:\\sdrtrunk\\sdr-trunk-windows-x86_64-v1.1.0-ap-3\\bin\\sdr-trunk.bat")), "Windows ignores case");
        assertFalse(StartAtSignIn.isFor(command,
            Path.of("C:\\SDRTrunk\\sdr-trunk-windows-x86_64-v1.1.0-ap-2\\bin\\sdr-trunk.bat")), "another version");
        assertFalse(StartAtSignIn.isFor(null, Path.of("C:\\SDRTrunk\\bin\\sdr-trunk.bat")));
        assertFalse(StartAtSignIn.isFor(command, null));
    }

    @Test
    public void theEntryHoldsTheQuotedLauncherPath()
    {
        Path launcher = Path.of("C:\\SDR Trunk\\bin\\sdr-trunk.bat");
        assertEquals("\"" + launcher + "\"", StartAtSignIn.addCommand(launcher).get(8));
        assertEquals(StartAtSignIn.VALUE_NAME, StartAtSignIn.addCommand(launcher).get(4));
        assertTrue(StartAtSignIn.deleteCommand().contains("/f"));
    }
}
