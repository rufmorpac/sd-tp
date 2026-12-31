package sd.server;

import java.util.LinkedHashMap;
import java.util.Map;

/** Conta de utilizador. O estado mutável é protegido pelo lock da sua instituição (só usado em Tokens). */
final class Account {
    final String name;
    final String password;
    final Institution institution;
    final boolean admin;

    // Protegidos por institution.lock:
    int used;                                          // tokens consumidos na janela atual
    final Map<Integer, TaskRun> tasks = new LinkedHashMap<>(); // tarefas em curso

    Account(String name, String password, Institution institution, boolean admin) {
        this.name = name;
        this.password = password;
        this.institution = institution;
        this.admin = admin;
    }
}
