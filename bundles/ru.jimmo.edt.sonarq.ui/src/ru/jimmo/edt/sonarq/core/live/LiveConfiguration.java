/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.core.live;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import ru.jimmo.edt.sonarq.core.model.SonarSeverity;

/**
 * The rules of the live analysis: the configuration of the language server and what the consumer has to know
 * about it. Made by {@link LiveConfigurations}. Rule keys have the form {@code bsl-language-server:NAME}.
 *
 * @param json the configuration of the language server
 * @param fingerprint identifies everything that influences a result
 * @param severities the severities of the profile, by rule key; empty without a server
 * @param evaluatedRules the rules the engine evaluates; without a server they come from the bundled catalogue
 * @param notEvaluatedRules the active rules of the profile that live analysis cannot evaluate: those of other
 *     repositories and those that are always off
 * @param hiddenRules the rules whose findings are left out of the results even if the engine reports them
 */
public record LiveConfiguration(String json, String fingerprint, Map<String, SonarSeverity> severities,
    Set<String> evaluatedRules, Set<String> notEvaluatedRules, Set<String> hiddenRules)
{
    /** The file name the language server looks for. */
    static final String FILE_NAME = ".bsl-language-server.json"; //$NON-NLS-1$

    private static final int FINGERPRINT_CHARS = 32;

    /** Makes the collections unmodifiable. */
    public LiveConfiguration
    {
        severities = Map.copyOf(severities);
        evaluatedRules = Set.copyOf(evaluatedRules);
        notEvaluatedRules = Set.copyOf(notEvaluatedRules);
        hiddenRules = Set.copyOf(hiddenRules);
    }

    /**
     * Creates a configuration and computes its fingerprint.
     *
     * @param json the configuration of the language server, not {@code null}
     * @param severities the severities by rule key, not {@code null}
     * @param evaluatedRules the evaluated rules, not {@code null}
     * @param notEvaluatedRules the active rules that are not evaluated, not {@code null}
     * @param hiddenRules the rules whose findings are left out, not {@code null}
     * @return the configuration, never {@code null}
     */
    static LiveConfiguration of(String json, Map<String, SonarSeverity> severities, Set<String> evaluatedRules,
        Set<String> notEvaluatedRules, Set<String> hiddenRules)
    {
        String identity = json + '\n' + new TreeMap<>(severities) + '\n' + new TreeSet<>(evaluatedRules) + '\n'
            + new TreeSet<>(hiddenRules);
        return new LiveConfiguration(json, sha256(identity).substring(0, FINGERPRINT_CHARS), severities,
            evaluatedRules, notEvaluatedRules, hiddenRules);
    }

    /**
     * Writes the configuration file of the language server.
     *
     * <p>The file is placed in a subfolder named by the fingerprint: a running server watches its file, and must
     * not see the rules of another configuration in the middle of its work.
     *
     * @param folder the parent folder, created when absent, not {@code null}
     * @return the written file, never {@code null}
     * @throws IOException if the file cannot be written
     */
    public Path write(Path folder) throws IOException
    {
        Path file = Files.createDirectories(folder.resolve(fingerprint)).resolve(FILE_NAME);
        if (!Files.isRegularFile(file) || !json.equals(Files.readString(file, StandardCharsets.UTF_8)))
        {
            Files.writeString(file, json, StandardCharsets.UTF_8);
        }
        return file;
    }

    /**
     * Computes the SHA-256 of a text.
     *
     * @param text the text, not {@code null}
     * @return the hash in hexadecimal form, never {@code null}
     */
    static String sha256(String text)
    {
        try
        {
            byte[] hash = MessageDigest.getInstance("SHA-256") //$NON-NLS-1$
                .digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        }
        catch (NoSuchAlgorithmException e)
        {
            // Every Java platform is required to provide SHA-256.
            throw new IllegalStateException(e);
        }
    }
}
