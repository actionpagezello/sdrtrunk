/*
 * *****************************************************************************
 * Copyright (C) 2014-2026 Dennis Sheirer
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>
 * ****************************************************************************
 */
package io.github.dsheirer.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork (ap-3): starts sdrtrunk when the user signs in to Windows.
 *
 * The switch is the user's own Run entry in the Windows registry (HKEY_CURRENT_USER), which holds the path of this
 * installation's launcher.  Windows is the record: nothing is stored in the sdrtrunk settings, so the switch shows
 * what Windows will do.  Each version is installed in its own folder, so an entry can point at another version; the
 * switch is on only when the entry starts this one.
 */
public final class StartAtSignIn
{
    private static final Logger LOG = LoggerFactory.getLogger(StartAtSignIn.class);
    static final String RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    static final String VALUE_NAME = "SDRTrunk";
    private static final String LAUNCHER = "sdr-trunk.bat";

    private StartAtSignIn()
    {
    }

    /**
     * Launcher of this installation, or null when this isn't Windows or the application wasn't started from an
     * installed copy (e.g. from the development environment).
     */
    public static Path getLauncher()
    {
        if(!OSType.getCurrentOSType().isWindows())
        {
            return null;
        }

        String home = System.getProperty("java.home");

        if(home == null)
        {
            return null;
        }

        Path launcher = Path.of(home, "bin", LAUNCHER);
        return Files.isRegularFile(launcher) ? launcher.toAbsolutePath().normalize() : null;
    }

    /**
     * Indicates if the switch can be used here
     */
    public static boolean isSupported()
    {
        return getLauncher() != null;
    }

    /**
     * Command that Windows runs at sign-in under the sdrtrunk entry, or null when there is none
     */
    public static String getRegisteredCommand()
    {
        if(!OSType.getCurrentOSType().isWindows())
        {
            return null;
        }

        Result result = run(List.of("reg", "query", RUN_KEY, "/v", VALUE_NAME));
        return result != null && result.exitCode() == 0 ? parse(result.output()) : null;
    }

    /**
     * Indicates if Windows starts this installation at sign-in
     */
    public static boolean isEnabled()
    {
        return isFor(getRegisteredCommand(), getLauncher());
    }

    /**
     * Adds or removes the entry
     * @param enabled true to start this installation at sign-in
     * @return true when Windows accepted the change
     */
    public static boolean setEnabled(boolean enabled)
    {
        Path launcher = getLauncher();

        if(launcher == null)
        {
            return false;
        }

        Result result = run(enabled ? addCommand(launcher) : deleteCommand());
        boolean changed = result != null && result.exitCode() == 0;

        if(changed)
        {
            LOG.info("Start at sign-in turned " + (enabled ? "on for [" + launcher + "]" : "off"));
        }
        else
        {
            LOG.warn("Start at sign-in could not be turned " + (enabled ? "on" : "off") +
                (result != null ? " - " + result.output().trim() : ""));
        }

        return changed;
    }

    static List<String> addCommand(Path launcher)
    {
        return List.of("reg", "add", RUN_KEY, "/v", VALUE_NAME, "/t", "REG_SZ", "/d", "\"" + launcher + "\"", "/f");
    }

    static List<String> deleteCommand()
    {
        return List.of("reg", "delete", RUN_KEY, "/v", VALUE_NAME, "/f");
    }

    /**
     * Reads the command from the output of reg query: a line of the value name, REG_SZ and the command
     */
    static String parse(String output)
    {
        if(output == null)
        {
            return null;
        }

        for(String line: output.split("\\R"))
        {
            String trimmed = line.trim();
            int type = trimmed.indexOf("REG_SZ");

            if(type > 0 && trimmed.regionMatches(true, 0, VALUE_NAME, 0, VALUE_NAME.length()))
            {
                String command = trimmed.substring(type + "REG_SZ".length()).trim();
                return command.isEmpty() ? null : command;
            }
        }

        return null;
    }

    /**
     * Indicates if the command starts the launcher
     */
    static boolean isFor(String command, Path launcher)
    {
        if(command == null || launcher == null)
        {
            return false;
        }

        String path = command.replace("\"", "").trim();
        return path.toLowerCase(Locale.ROOT).equals(launcher.toString().toLowerCase(Locale.ROOT));
    }

    private record Result(int exitCode, String output)
    {
    }

    private static Result run(List<String> command)
    {
        try
        {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            process.getOutputStream().close();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

            if(!process.waitFor(10, TimeUnit.SECONDS))
            {
                process.destroyForcibly();
                return null;
            }

            return new Result(process.exitValue(), output);
        }
        catch(IOException e)
        {
            LOG.warn("Start at sign-in: can't run [" + command.getFirst() + "] - " + e.getMessage());
        }
        catch(InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }

        return null;
    }
}
