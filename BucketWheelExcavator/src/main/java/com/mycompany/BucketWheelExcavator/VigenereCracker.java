/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.mycompany.BucketWheelExcavator;

/**
 *
 * uses text from http://gwicks.net/dictionaries.htm
 */
import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class VigenereCracker {

    private static final AtomicBoolean stopSearch = new AtomicBoolean(false);
    private static final int MAX_KEY_LENGTH = 20; // Increase cautiously: 26^5 = 11,881,376
    private static final int TOP_RESULTS = 100;
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz";
    private static final AtomicBoolean highscoreMode = new AtomicBoolean(false);
    private static final AtomicInteger bestScore = new AtomicInteger(-1);

    private enum KeySource {
        BRUTE_FORCE,
        MUTATOR
        // Add another source here later, e.g. GENETIC_SEARCH
    }

    private record BestCandidate(String key, KeySource source) {}

    private static final AtomicReference<BestCandidate> bestCandidate
            = new AtomicReference<>();

    private static final class Result {

        final String key;
        final String plaintext;
        final int score;

        Result(String key, String plaintext, int score) {
            this.key = key;
            this.plaintext = plaintext;
            this.score = score;
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            System.err.println("Usage: java VigenereCracker <ciphertext>");
            return;
        }

        printHelp();

        String ciphertext = args[0];
        Set<String> dictionary = loadDictionary();
        if (dictionary.isEmpty()) {
            System.err.println("english3.txt is missing or empty.");
            return;
        }

        List<Result> results = Collections.synchronizedList(new ArrayList<>());

        int threadCount = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        Thread mutator = new Thread(
                () -> mutateBestKey(ciphertext, dictionary, results, highscoreMode),
                "key-mutator");
        mutator.start();

        Thread coordinator = new Thread(() -> {
            try {
                for (int length = 1;
                        length <= MAX_KEY_LENGTH && !stopSearch.get();
                        length++) {

                    List<Future<?>> tasks = new ArrayList<>();

                    // Split this key length into 26 searches, one per first letter.
                    for (char first : ALPHABET.toCharArray()) {
                        if (stopSearch.get()) {
                            break;
                        }

                        final int keyLength = length;
                        final char firstLetter = first;

                        tasks.add(executor.submit(() -> {
                            char[] key = new char[keyLength];
                            key[0] = firstLetter;
                            searchKeys(key, 1, ciphertext, dictionary, results,
                                    stopSearch, highscoreMode, bestScore);
                        }));
                    }

                    for (Future<?> task : tasks) {
                        if (stopSearch.get()) {
                            break;
                        }
                        task.get();
                    }

                    if (!stopSearch.get()) {
                        System.out.println("Finished searching keys of length " + length);
                    }
                }

                if (!stopSearch.get()) {
                    System.out.println("Search complete.");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                System.err.println("Search failed: " + e.getCause());
            }
        }, "search-coordinator");

        coordinator.start();

        // An empty line prints the next highest-ranked result.
        // Type a key to decrypt directly. Type "quit" to exit.
        Set<String> shownKeys = new HashSet<>();
        Scanner input = new Scanner(System.in);

        while (true) {
            System.out.print("> ");
            if (!input.hasNextLine()) {
                break; // End of input
            }

            String line = input.nextLine().trim();
            if (line.equalsIgnoreCase("quit")) {
                stopSearch(executor, coordinator, mutator);
                break;

            } else if (line.equalsIgnoreCase("help")) {
                printHelp();

            } else if (line.equalsIgnoreCase("highscore")) {
                boolean enabled = !highscoreMode.get();
                highscoreMode.set(enabled);
                System.out.println("High-score output " + (enabled ? "enabled." : "disabled."));

            } else if (!line.isEmpty()) {
                System.out.println(decrypt(ciphertext, line));

            } else {
                Result next = nextUnshownResult(results, shownKeys);
                if (next == null) {
                    System.out.println("No unshown results yet.");
                } else {
                    shownKeys.add(next.key);
                    System.out.printf("Key: %s | Dictionary words: %d%n%s%n",
                            next.key, next.score, next.plaintext);
                }
            }
        }

        stopSearch(executor, coordinator, mutator);

    }

    private static void printHelp() {
        System.out.println("""
                           
                           
Commands while running:
    Press Enter     Show the highest-ranked result not shown yet
    Type a key      Decrypt the ciphertext with that key
    Type quit       Stop the search and exit
    Type highscore  Toggles whether to print better keys automatically
                                   
The search checks lowercase keys up to 20.
    It reads its newline-separated word list from "src\\main\\resources\\english3.txt"
    in the current directory.""");

    }

    private static Set<String> loadDictionary() throws IOException {
        try (InputStream in
                = VigenereCracker.class.getResourceAsStream("/english3.txt")) {
            if (in == null) {
                throw new FileNotFoundException("Could not find /english3.txt");
            }

            Set<String> words = new HashSet<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String word = line.trim().toLowerCase(Locale.ROOT);
                    if (!word.isEmpty()) {
                        words.add(word);
                    }
                }
            }
            return words;
        }
    }

    private static void searchKeys(
            char[] key, int position, String ciphertext,
            Set<String> dictionary, List<Result> results,
            AtomicBoolean stop, AtomicBoolean highscoreMode,
            AtomicInteger bestScore) {

        if (stop.get() || Thread.currentThread().isInterrupted()) {
            return;
        }

        if (position == key.length) {
            String candidateKey = new String(key);
            String plaintext = decrypt(ciphertext, candidateKey);
            int score = countDictionaryWords(plaintext, dictionary);

            int previousBest = bestScore.getAndUpdate(
                    previous -> Math.max(previous, score));

            if (score > previousBest) {
                bestCandidate.set(new BestCandidate(candidateKey, KeySource.BRUTE_FORCE));

                if (highscoreMode.get()) {
                    synchronized (System.out) {
                        System.out.printf(
                                "%nBrute force found new high score! Key: %s | Dictionary words: %d%n%s%n",
                                candidateKey, score, plaintext);
                    }
                }
            }

            synchronized (results) {
                results.add(new Result(candidateKey, plaintext, score));
                results.sort(Comparator.comparingInt((Result r) -> r.score).reversed());
                if (results.size() > TOP_RESULTS) {
                    results.remove(results.size() - 1);
                }
            }
            return;
        }

        for (int i = 0; i < ALPHABET.length(); i++) {
            key[position] = ALPHABET.charAt(i);
            searchKeys(key, position + 1, ciphertext, dictionary, results, stop, highscoreMode, bestScore);
        }
    }

    private static Result nextUnshownResult(List<Result> results, Set<String> shownKeys) {
        synchronized (results) {
            for (Result result : results) {
                if (!shownKeys.contains(result.key)) {
                    return result;
                }
            }
        }
        return null;
    }

    private static int countDictionaryWords(String text, Set<String> dictionary) {
        int count = 0;
        for (String token : text.toLowerCase(Locale.ROOT).split("[^a-z]+")) {
            if (!token.isEmpty() && dictionary.contains(token)) {
                count++;
            }
        }
        return count;
    }

    private static String decrypt(String ciphertext, String key) {
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Key must not be empty.");
        }

        StringBuilder output = new StringBuilder(ciphertext.length());
        int keyIndex = 0;

        for (char c : ciphertext.toCharArray()) {
            if (c >= 'a' && c <= 'z') {
                int shift = Character.toLowerCase(key.charAt(keyIndex % key.length())) - 'a';
                output.append((char) ('a' + (c - 'a' - shift + 26) % 26));
                keyIndex++;
            } else if (c >= 'A' && c <= 'Z') {
                int shift = Character.toLowerCase(key.charAt(keyIndex % key.length())) - 'a';
                output.append((char) ('A' + (c - 'A' - shift + 26) % 26));
                keyIndex++;
            } else {
                output.append(c);
            }
        }
        return output.toString();
    }

    private static void mutateBestKey(
            String ciphertext,
            Set<String> dictionary,
            List<Result> results,
            AtomicBoolean highscoreMode) {

        BestCandidate lastCandidate = null;
        String seed = "";

        while (!stopSearch.get() && !Thread.currentThread().isInterrupted()) {
            BestCandidate current = bestCandidate.get();

            if (current == null) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                continue;
            }

            if (!current.equals(lastCandidate)) {
                lastCandidate = current;

                seed = switch (current.source()) {
                    case BRUTE_FORCE ->
                        current.key() + current.key();
                    case MUTATOR ->
                        current.key();
                };
            }

            char[] candidate = seed.toCharArray();
            boolean improved = false;

            for (int blockSize = 1;
                    blockSize <= candidate.length && !stopSearch.get();
                    blockSize++) {

                improved = tryBlockMutations(
                        candidate, blockSize, ciphertext, dictionary, results,
                        highscoreMode);

                if (blockSize >= 4) {
                    System.out.printf("Mutator: checked blocks of size %d | Seed: %s%n",
        blockSize, seed);

                }

                // A new best was found while this seed was being tested.
                if (!lastCandidate.equals(bestCandidate.get())) {
                    break;
                }

                if (improved) {
                    break;
                }
            }

            if (!improved && lastCandidate.equals(bestCandidate.get())) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private static boolean tryBlockMutations(
            char[] candidate,
            int blockSize,
            String ciphertext,
            Set<String> dictionary,
            List<Result> results,
            AtomicBoolean highscoreMode) {

        if (stopSearch.get() || Thread.currentThread().isInterrupted()) {
            return false;
        }

        // We slide a window of size 'blockSize' across the key
        for (int i = 0; i <= candidate.length - blockSize; i++) {
            char[] originalBlock = new char[blockSize];
            System.arraycopy(candidate, i, originalBlock, 0, blockSize);

            // Recursively try all combinations for this specific block
            if (mutateBlock(
                    candidate, i, 0, blockSize, ciphertext, dictionary, results,
                    highscoreMode)) {

                // Restore the block before returning true
                System.arraycopy(originalBlock, 0, candidate, i, blockSize);
                return true;
            }

            // Restore the block for the next sliding window position
            System.arraycopy(originalBlock, 0, candidate, i, blockSize);
        }

        return false;
    }

    private static boolean mutateBlock(
            char[] candidate,
            int offset,
            int blockPos,
            int blockSize,
            String ciphertext,
            Set<String> dictionary,
            List<Result> results,
            AtomicBoolean highscoreMode) {

        if (blockPos == blockSize) {
            String key = new String(candidate);
            int score = countDictionaryWords(decrypt(ciphertext, key), dictionary);

            int previousBest = bestScore.getAndUpdate(
                    previous -> Math.max(previous, score));

                       if (score > previousBest) {
                bestCandidate.set(new BestCandidate(key, KeySource.MUTATOR));

                synchronized (results) {
                    results.add(new Result(key, decrypt(ciphertext, key), score));
                    results.sort(Comparator.comparingInt((Result r) -> r.score).reversed());
                    if (results.size() > TOP_RESULTS) {
                        results.remove(results.size() - 1);
                    }
                }

                if (highscoreMode.get()) {
                    synchronized (System.out) {
                        System.out.printf(
                                "%nMutator found new high score! Key: %s | Dictionary words: %d%n%s%n",
                                key, score, decrypt(ciphertext, key));
                    }
                }

                return true;
            }
            return false;
        }

        for (int i = 0; i < ALPHABET.length(); i++) {
            candidate[offset + blockPos] = ALPHABET.charAt(i);
            if (mutateBlock(candidate, offset, blockPos + 1, blockSize, ciphertext, dictionary, results, highscoreMode)) {
                return true;
            }
        }

        return false;
    }

    private static void stopSearch(
            ExecutorService executor,
            Thread coordinator,
            Thread mutator) {

        stopSearch.set(true);
        executor.shutdownNow();
        coordinator.interrupt();
        mutator.interrupt();
    }

}
