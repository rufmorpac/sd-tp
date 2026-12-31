package sd.server;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Registo de contas e instituições.
 * Lock de leitura/escrita: logins e consultas (leituras) são muito mais
 * frequentes do que registos (escritas), e podem correr em paralelo.
 */
final class Users {
    private final ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
    private final Map<String, Account> accounts = new HashMap<>();
    private final Map<String, Institution> institutions = new HashMap<>();

    Users(String adminName, String adminPassword) {
        Institution adminInst = new Institution("admin");
        institutions.put(adminInst.name, adminInst);
        accounts.put(adminName, new Account(adminName, adminPassword, adminInst, true));
    }

    Account register(String name, String password, String institution) throws CoordException {
        if (name.isEmpty() || institution.isEmpty()) throw new CoordException("nome e instituição são obrigatórios");
        rw.writeLock().lock();
        try {
            if (accounts.containsKey(name)) throw new CoordException("utilizador já existe: " + name);
            Institution inst = institutions.get(institution);
            if (inst == null) {
                inst = new Institution(institution); // criada com o limite institucional L_I (configuração global)
                institutions.put(institution, inst);
            }
            Account a = new Account(name, password, inst, false);
            accounts.put(name, a);
            return a;
        } finally {
            rw.writeLock().unlock();
        }
    }

    Account login(String name, String password) throws CoordException {
        rw.readLock().lock();
        try {
            Account a = accounts.get(name);
            if (a == null || !a.password.equals(password)) throw new CoordException("credenciais inválidas");
            return a;
        } finally {
            rw.readLock().unlock();
        }
    }

    Account account(String name) throws CoordException {
        rw.readLock().lock();
        try {
            Account a = accounts.get(name);
            if (a == null) throw new CoordException("utilizador inexistente: " + name);
            return a;
        } finally {
            rw.readLock().unlock();
        }
    }

    Institution institution(String name) throws CoordException {
        rw.readLock().lock();
        try {
            Institution i = institutions.get(name);
            if (i == null) throw new CoordException("instituição inexistente: " + name);
            return i;
        } finally {
            rw.readLock().unlock();
        }
    }
}
