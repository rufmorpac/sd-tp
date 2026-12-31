package sd.server;

import java.util.ArrayDeque;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Instituição e respetivo estado de tokens.
 *
 * O lock da instituição protege TODO o estado de tokens da instituição e das
 * suas contas (consumo, etapas paradas, tarefas em curso). Só a classe Tokens
 * o adquire: o resto do coordenador passa sempre pelos métodos dela.
 */
final class Institution {
    final String name;
    final ReentrantLock lock = new ReentrantLock();

    // Protegidos por lock:
    int used;                                            // tokens consumidos na janela atual
    final ArrayDeque<StageRun> parked = new ArrayDeque<>(); // etapas paradas por falta de tokens (FIFO)

    Institution(String name) {
        this.name = name;
    }
}
