# Trabalho prático de SD: serviço de execução de tarefas

## Compilar e correr

```bash
mkdir -p out && javac -d out $(find src -name '*.java')

# 1. Coordenador: porta, T (tokens por etapa), L_C (limite por cliente), L_I (limite por instituição)
java -cp out sd.server.Coordinator 12345 1 100 1000

# 2. Agentes: o programa fornecido (precisa de Java 25) ...
java -jar agent.jar A 7001 2        # tipo, porta, N (máximo de pedidos concorrentes)
java -jar agent.jar B 7002 2
java -jar agent.jar C 7003 2
#    ... ou o agente falso deste projeto (corre em qualquer Java)
java -cp out sd.agent.TestAgent A 7001 200     # tipo, porta, atraso em ms

# 3. Interface (pode haver várias abertas ao mesmo tempo)
java -cp out sd.client.ClientUI localhost 12345
```

Se os acentos aparecerem como `?`, acrescentem `-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8` ao comando `java`.

Exemplo de sessão (conta de administrador: `admin` / `admin`):

```
login admin admin
addagent A localhost 7001 2
addagent B localhost 7002 2
addagent C localhost 7003 2
register joao pw uminho
login joao pw
submit 1:A,2:B,3:C,4:A|1>2,1>3,2>4,3>4 x y
status
```

Formato do grafo na interface: `etapas|arestas`, por exemplo `1:A,2:B|1>2`. A entrada e a saída são deduzidas.

## Notas sobre o programa `agent` fornecido

- **Formato confirmado:** o `agent.jar` lê `readInt` + `readUTF` e responde com `writeInt` + `writeUTF`, que é o formato do `AgentCodec`. Testado de ponta a ponta.
- **Precisa de Java 25:** foi compilado com essa versão. Com um Java mais antigo dá `UnsupportedClassVersionError`. O coordenador e o cliente correm em Java 21 ou mais recente.
- **O máximo no `addagent` tem de ser igual ao N do agente.** O agente só atende N ligações de cada vez. Se registarem um máximo maior, as ligações a mais ficam aceites mas nunca são servidas, e as etapas enviadas por elas ficam à espera para sempre.
- **Opção `-i`** (`java -jar agent.jar A 7001 2 -i`): cada resposta só sai depois de carregar Enter. É ótima para a apresentação, porque deixa mostrar ao vivo etapas em curso, a remoção de um agente à espera dos RPCs e as filas a encher.

## Estrutura

| Pacote | Conteúdo |
|---|---|
| `sd.common` | Protocolo (`Protocol`), serialização (`Wire`), grafo (`Graph`), conexão com tags (`TaggedConnection`) |
| `sd.server` | Coordenador |
| `sd.client` | Biblioteca do cliente (`ClientLib`, `Demultiplexer`) e interface (`ClientUI`) |
| `sd.agent` | Agente falso para testes |
| `sd.bench` | Testes de desempenho e robustez |

## Decisões de desenho (para o relatório)

1. **Etapas à espera não ocupam threads.** Cada conexão a um agente tem uma thread (`AgentWorker`) que tira etapas da fila do seu tipo (`TypeQueue`). Uma etapa pronta é só um objeto numa fila. O número de threads de execução é fixo, igual à soma das capacidades dos agentes, por muitos clientes que haja. *(Coulouris 7.4, pool de workers)*
2. **Acordar só quem pode avançar.** Há um lock e uma condição por tipo de agente, e pôr uma etapa do tipo B faz `signal` a um só worker de B. O `signalAll` só se usa na remoção de agentes, que é rara. *(Herlihy & Shavit cap. 8)*
3. **Tokens sem threads bloqueadas.** Os tokens cobram-se quando o worker vai enviar a etapa. Se não houver tokens, a etapa vai para a lista "parked" da instituição e o worker segue para a próxima. Uma nova janela liberta as paradas por ordem de chegada.
4. **Um lock por instituição** protege o consumo da instituição e das suas contas. A verificação dos dois limites fica atómica sem ordenar dois locks, e instituições diferentes nunca competem.
5. **Granularidade dos locks:** `ReentrantReadWriteLock` nos utilizadores e no registo de agentes (muitas leituras, poucas escritas), um lock por tarefa para os contadores de dependências, e um lock por tipo nas filas. *(Java Concurrency in Practice cap. 11)*
6. **Ordem global de locks** (sem deadlock): `Agents.rw` → `TypeQueue`; `Institution` → `Outbox`. O lock da `TaskRun` é sempre libertado antes de adquirir outro. Nenhum lock fica preso durante I/O de rede. *(Java Concurrency in Practice cap. 10)*
7. **Clientes lentos:** cada conexão tem uma thread de escrita e uma fila (`Outbox`), e só essa thread escreve no socket. A fila é limitada: se encher porque o cliente não lê, a conexão é fechada.
8. **Cliente com várias threads:** cada pedido tem uma tag nova, e o `Demultiplexer` entrega cada resposta à thread certa. O `SUBMIT` recebe várias mensagens com a mesma tag (aceite, bloqueada, retomada, resultado). *(Coulouris 5.2, requestId)*
9. **Falha de um agente a meio de um RPC:** a etapa é repetida noutro agente do mesmo tipo. Como os agentes não têm estado, a semântica at-least-once é segura. Os tokens não são cobrados duas vezes. *(Coulouris 5.2)*
10. **Remoção de agentes:** o agente deixa de receber etapas novas, e a remoção só termina quando acabam os RPCs em curso.
11. **Pedidos lentos do administrador** (registar e remover agentes) correm numa thread à parte, para não atrasarem os outros pedidos da mesma conexão.

## Testes de desempenho

```bash
# débito e latência com 1, 5, 20, 50 clientes (4 threads por cliente, 40 tarefas cada)
java -cp out sd.bench.Bench load localhost 12345 20 40 4 "1:A,2:B,3:C,4:A|1>2,1>3,2>4,3>4"

# robustez: cliente que nunca lê as respostas (correr ao mesmo tempo que o anterior)
java -cp out sd.bench.Bench slow localhost 12345 20000 "1:C"
```

Para os testes de carga, arranquem o coordenador com limites altos (por exemplo `1 1000000 10000000`), para os tokens não bloquearem. Para ver o fecho por cliente lento mais depressa, usem `-Doutbox.max=500` no coordenador.

Resultados obtidos numa máquina de 2 cores, com agentes de 20 ms e 8 conexões por tipo:

| Clientes | Débito (tarefas/s) | Latência média | p95 |
|---|---|---|---|
| 1 | 53 | 75 ms | 129 ms |
| 5 | 183 | 104 ms | 112 ms |
| 20 | 192 | 403 ms | 422 ms |
| 50 | 192 | 1012 ms | 1068 ms |

O débito satura em cerca de 200 tarefas/s. É o limite dos agentes do tipo A: cada tarefa tem duas etapas A e há 8 conexões de 20 ms, o que dá 400 etapas/s. A partir daí, a latência cresce linearmente com o número de clientes (tempo em fila), e o número de threads do coordenador não depende do número de etapas à espera. O cliente lento foi desligado sem afetar os outros clientes.

## Limitações conhecidas (para discutir no relatório)

- Com limites de tokens altos, um cliente que submete muitas tarefas pode encher a fila de um tipo e atrasar os outros (a fila é FIFO global por tipo). Os tokens por cliente são o mecanismo que limita isto.
- Uma etapa que faz falhar todos os agentes é repetida indefinidamente.
- O ponto 8 (avançado) não está implementado.
