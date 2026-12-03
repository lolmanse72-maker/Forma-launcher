package ua.dot.forma;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

/** An app-only shell. No subprocesses, network, absolute device paths or shell evaluation. */
final class MiniShell {
    static final String HELP = "Команды: help, pwd, ls [путь], cd [путь], mkdir <путь>, touch <путь>,\n"
            + "cat <файл>, echo <текст> [> файл | >> файл], rm <файл>, history, clear.\n"
            + "Это терминал Forma. Для полноценного Linux-окружения открой Termux.";
    private final Path root;
    private Path cwd;
    private final List<String> history = new ArrayList<>();

    MiniShell(Path root) throws IOException {
        this.root = Files.createDirectories(root).toRealPath();
        this.cwd = this.root;
    }
    String pwd() { return "/" + root.relativize(cwd); }
    List<String> history() { return Collections.unmodifiableList(history); }

    private Path path(String value) throws IOException {
        Path p = value.startsWith("/") ? root.resolve(value.substring(1)) : cwd.resolve(value);
        p = p.normalize();
        if (!p.startsWith(root)) throw new IOException("Нельзя выйти из папки Forma.");
        for (Path at = p; at != null && !at.equals(root); at = at.getParent()) {
            if (Files.isSymbolicLink(at)) throw new IOException("Символические ссылки не поддерживаются.");
        }
        return p;
    }
    String run(String line) {
        line = line.trim();
        if (line.isEmpty()) return "";
        if (line.length() > 4096) return "Слишком длинная команда.";
        history.add(line);
        if (history.size() > 100) history.remove(0);
        try {
            List<Token> tokens = parse(line);
            List<String> parts = new ArrayList<>();
            for (Token token : tokens) parts.add(token.text);
            if (parts.isEmpty()) return "";
            String arg = parts.size() > 1 ? parts.get(1) : "";
            switch (parts.get(0)) {
                case "help": return HELP;
                case "pwd": return pwd();
                case "history": return String.join("\n", history);
                case "clear": return "";
                case "ls":
                    try (Stream<Path> entries = Files.list(path(arg))) {
                        List<String> names = new ArrayList<>();
                        entries.limit(200).map(p -> p.getFileName().toString() + (Files.isDirectory(p) ? "/" : "")).sorted().forEach(names::add);
                        return String.join("\n", names);
                    }
                case "cd": {
                    Path p = path(arg.isEmpty() ? "/" : arg);
                    if (!Files.isDirectory(p)) return "Такой папки нет.";
                    cwd = p;
                    return "";
                }
                case "mkdir": Files.createDirectory(path(required(arg))); return "";
                case "touch": {
                    Path p = path(required(arg));
                    if (!Files.exists(p)) Files.createFile(p);
                    else if (!Files.isRegularFile(p)) return "Это не файл.";
                    return "";
                }
                case "cat": {
                    Path p = path(required(arg));
                    if (!Files.isRegularFile(p) || Files.size(p) > 65536) return "Нужен текстовый файл не больше 64 КБ.";
                    return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                }
                case "rm": {
                    Path p = path(required(arg));
                    if (!Files.isRegularFile(p)) return "Можно удалить только файл.";
                    Files.delete(p);
                    return "";
                }
                case "echo": {
                    int op = -1;
                    for (int j = 1; j < parts.size(); j++) if (tokens.get(j).operator) { op = j; break; }
                    if (op < 0) return String.join(" ", parts.subList(1, parts.size()));
                    if (op + 2 != parts.size()) return "Укажи один файл после знака перенаправления.";
                    Path p = path(required(parts.get(op+1)));
                    byte[] bytes = (String.join(" ", parts.subList(1, op)) + "\n").getBytes(StandardCharsets.UTF_8);
                    if (parts.get(op).equals(">>")) {
                        long size = Files.exists(p) ? Files.size(p) : 0;
                        if (size + bytes.length > 65536) return "Лимит файла: 64 КБ.";
                        Files.write(p, bytes, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
                    } else Files.write(p, bytes);
                    return "";
                }
                default: return "Неизвестная команда. Введи help.";
            }
        } catch (java.nio.file.NoSuchFileException e) {
            return "Файл или папка не найдены.";
        } catch (java.nio.file.FileAlreadyExistsException e) {
            return "Файл или папка уже существует.";
        } catch (Exception e) {
            return "Операция не выполнена: " + e.getClass().getSimpleName();
        }
    }
    private static String required(String value) throws IOException {
        if (value.isEmpty()) throw new IOException("Нужен путь.");
        return value;
    }
    private static final class Token {
        final String text; final boolean operator;
        Token(String text, boolean operator) { this.text=text; this.operator=operator; }
    }
    private static List<Token> parse(String line) throws IOException {
        List<Token> parts = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        char quote = 0;
        for (int i=0; i<line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0; else token.append(c);
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '>' || Character.isWhitespace(c)) {
                if (token.length()>0) { parts.add(new Token(token.toString(), false)); token.setLength(0); }
                if (c=='>') {
                    if (i+1<line.length() && line.charAt(i+1)=='>') { parts.add(new Token(">>", true)); i++; }
                    else parts.add(new Token(">", true));
                }
            } else token.append(c);
        }
        if (quote != 0) throw new IOException("Не закрыта кавычка.");
        if (token.length()>0) parts.add(new Token(token.toString(), false));
        return parts;
    }
}
