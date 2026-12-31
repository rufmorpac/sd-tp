package sd.server;

import java.util.List;

/**
 * Uma etapa pronta a executar (todas as dependências concluídas).
 * Uma etapa à espera é só este objeto numa fila: não ocupa nenhuma thread.
 *
 * tokensPaid é escrito sob o lock da instituição e lido pelo worker depois de
 * tirar a etapa de uma TypeQueue; a passagem pelo lock da fila garante a
 * visibilidade.
 */
final class StageRun {
    final TaskRun task;
    final int stageId;
    final String type;
    final List<String> input;
    boolean tokensPaid;

    StageRun(TaskRun task, int stageId, String type, List<String> input) {
        this.task = task;
        this.stageId = stageId;
        this.type = type;
        this.input = input;
    }
}
