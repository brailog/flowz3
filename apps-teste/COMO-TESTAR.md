# Como testar os apps à mão: provocar (ou não) cada vazamento

Este guia mostra, app por app, **o que digitar ou marcar** para fazer o dado sensível vazar (ou
não), e o que aparece no monitor. Serve para conferir com os próprios olhos o que a ferramenta
diz no `analise.json`: um fluxo **SAT** tem uma entrada que o provoca; um fluxo **UNSAT** nunca
acontece, com nenhuma entrada.

Todos os casos abaixo foram executados no emulador do projeto (Android 9) em 16/11/2026, e a
saída do monitor mostrada é a real.

---

## 1. Preparar

Dois terminais, na raiz do repositório:

```bash
# terminal 1: liga o emulador (sem janela), instala os 8 apps e mostra a tela com o scrcpy
apps-teste/rodar-apps.sh --emulador

# terminal 2: monitor de vazamentos (fica aberto; Ctrl+C para sair)
apps-teste/rodar-apps.sh --monitorar
```

Para abrir um app depois de fechá-lo: na tela inicial do emulador, arraste de baixo para cima
(gaveta de apps) e toque em `app01-in…`, `app02-s…` etc.

## 2. Onde ver os "alertas" e os logs

| O quê | Como | O que mostra |
|---|---|---|
| **Monitor de vazamentos** | `apps-teste/rodar-apps.sh --monitorar` | Ao vivo: cada `Log.i` com tag `FLOWZ3` e cada SMS enviado, com o app de origem. Marca `<== VAZAMENTO (IMEI)` quando o texto contém o dado sensível. |
| SMS enviados | `apps-teste/rodar-apps.sh --sms` | Todos os SMS guardados no emulador (destino, texto). |
| Log cru do Android | `~/Android/Sdk/platform-tools/adb logcat -s FLOWZ3` | Só as linhas `Log.i("FLOWZ3", ...)`. |
| App fechou com erro? | `~/Android/Sdk/platform-tools/adb logcat -s AndroidRuntime:E` | A exceção que derrubou o app. |
| **Alertas da ferramenta** (análise estática) | `./flowz3.sh -d 01` | Os fluxos que o FlowDroid encontrou e o veredito do Z3 (SAT/UNSAT/UNKNOWN), com condições e modelo. |

O **dado sensível** é o IMEI devolvido por `getDeviceId()`. No emulador ele é
`358240051111110` (o monitor mostra o valor ao iniciar).

Os SMS vão para `5554`, o número do **próprio emulador**: a mensagem sai (fica em "enviadas"),
chega na caixa de entrada e aparece como **notificação do app Mensagens**, vinda de
"(555) 521-5554", com o IMEI no texto. Para ver, puxe a barra de notificações para baixo ou abra
o app Mensagens. O monitor mostra as duas pontas: `SMS para 5554` (o app enviou) e
`SMS recebido` (chegou ao aparelho).

## 3. App por app

Em todos os apps com campo de texto: **digite só números** onde se pede número. Texto ou campo
vazio faz `Integer.parseInt` lançar `NumberFormatException` e o app fecha (não é vazamento, é o
app de teste que não trata entrada inválida).

### app01-inteiros — campo `nivel`

```java
if (nivel > 10) {
    if (nivel < 5) { Log.i("FLOWZ3", id); }          // fluxo A (linha 47)
    sms.sendTextMessage("5554", null, id, ...);       // fluxo B (linha 49)
}
```

| Fluxo | Ferramenta diz | Para provocar | Para não provocar |
|---|---|---|---|
| A — `Log.i` | **UNSAT** (impossível) | impossível: exige `nivel > 10` e `nivel < 5` | qualquer valor |
| B — SMS | **SAT** (`nivel = 15`) | `nivel` > 10, ex.: **15** | `nivel` ≤ 10, ex.: 3 |

Monitor com `15` (com `3`, nada aparece):

```
[00:33:58] app01  SMS para 5554: "358240051111110"   <== VAZAMENTO (IMEI)
[00:34:00] (aparelho) SMS recebido de +15555215554: "358240051111110" (notificação no app Mensagens)
```

### app02-strings — campo `cupom`

```java
if (cupom.length() == 6 && cupom.startsWith("VIP")) Log.i("FLOWZ3", id);   // A (linha 42)
if (cupom.equals("A") && cupom.length() == 3) sms.sendTextMessage(...id...); // B (linha 45)
```

| Fluxo | Ferramenta diz | Para provocar | Para não provocar |
|---|---|---|---|
| A — `Log.i` | **SAT** (`campoCupom = "VIPACB"`) | 6 caracteres começando com VIP, ex.: **VIP123** | `VIP12` (5 caracteres), `ABC123` |
| B — SMS | **UNSAT** | impossível: "A" tem tamanho 1, nunca 3 | qualquer texto (testado: `A`) |

Monitor com `VIP123`:

```
[00:34:08] app02  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)
```

### app03-booleanos — caixas `VIP` e `Cliente novo`

```java
boolean liberado = vip;
if (vip && !novo)     Log.i("FLOWZ3", id);           // A (linha 48)
if (vip && !liberado) sms.sendTextMessage(...id...);  // B (linha 51)
if (vip || novo)      Log.i("FLOWZ3", id);           // C (linha 54)
```

| Fluxo | Ferramenta diz | Para provocar | Para não provocar |
|---|---|---|---|
| A — `Log.i` | **SAT** (`vip = true, novo = false`) | marcar **só VIP** | marcar Cliente novo, ou nada |
| B — SMS | **UNSAT** | impossível: `liberado` é cópia de `vip` | qualquer combinação |
| C — `Log.i` | **SAT** (`vip = true, novo = false`) | marcar **VIP ou Cliente novo** (ou os dois) | não marcar nada |

Monitor (cada combinação, depois de tocar em Enviar):

```
só VIP            → [00:34:25] app03  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)   (fluxo A)
                    [00:34:25] app03  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)   (fluxo C)
só Cliente novo   → [00:34:30] app03  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)   (fluxo C)
VIP + Cliente novo→ [00:34:36] app03  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)   (fluxo C)
nenhuma           → (nada)
```

As caixas continuam marcadas depois de Enviar: desmarque antes de testar outra combinação (ou
feche e reabra o app).

### app04-interprocedural — campo `valor` (x)

```java
if (x > 0) enviarSeNegativo(x, id);   // dentro: if (valor < 0) sms(...dado...)   A (linha 49)
registrarSeGrande(x, id);             // dentro: if (valor > 100) Log.i(dado)      B (linha 55)
```

| Fluxo | Ferramenta diz | Para provocar | Para não provocar |
|---|---|---|---|
| A — SMS (no método auxiliar) | **UNSAT** | impossível: o chamador exige x > 0 e o auxiliar exige o mesmo valor < 0 | qualquer valor (testado: 50, -5) |
| B — `Log.i` (no método auxiliar) | **SAT** (`x = 125`) | `valor` > 100, ex.: **150** | ≤ 100, ex.: 50 |

Monitor com `150` (com `50` e `-5`, nada aparece):

```
[00:34:47] app04  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)
```

### app05-laco — campo `valor` (limite)

```java
int tentativas = 0;
while (tentativas < limite) tentativas++;
if (tentativas == 3) Log.i("FLOWZ3", id);   // A (linha 48)
```

| Fluxo | Ferramenta diz | Para provocar | Para não provocar |
|---|---|---|---|
| A — `Log.i` | **UNKNOWN** com k = 1 ou 2; **SAT** com k = 3 (`limite = 3`) | exatamente **3** | qualquer outro, ex.: 5, 2, 0 |

Monitor com `3` (com `5`, nada aparece):

```
[00:35:04] app05  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)
```

Para ver o efeito de *k* na ferramenta: `./flowz3.sh -d -k 1 05` (UNKNOWN) e
`./flowz3.sh -d -k 3 05` (SAT).

### app06-nao-traduzivel — campo `nivel`

```java
if (Math.random() > 0.5) Log.i("FLOWZ3", id);                 // A (linha 44)
int quadrado = nivel * nivel;
if (quadrado < 0) sms.sendTextMessage(...id...);              // B (linha 48)
```

| Fluxo | Ferramenta diz | Para provocar | Para não provocar |
|---|---|---|---|
| A — `Log.i` | **UNKNOWN** (não modela `double`) | qualquer valor: acontece em **~metade** dos toques (sorteio) | não dá para garantir |
| B — SMS | **UNKNOWN** (não modela `a * b`) | overflow do `int`: **46341** (46341² passa de 2³¹ − 1 e "dá a volta" para negativo); também 50000 | 10, 46340 |

Este é o app de **soundiness**: os dois vazamentos acontecem de verdade, e a ferramenta, que não
sabe calcular essas condições, responde UNKNOWN; o importante é que **nunca** responde UNSAT.

Monitor: `46341` três vezes (três SMS; o sorteio do fluxo A não saiu nenhuma vez) e depois `10`
três vezes (nenhum SMS; o sorteio saiu nas três):

```
[00:35:17] app06  SMS para 5554: "358240051111110"   <== VAZAMENTO (IMEI)
[00:35:22] app06  SMS para 5554: "358240051111110"   <== VAZAMENTO (IMEI)
[00:35:28] app06  SMS para 5554: "358240051111110"   <== VAZAMENTO (IMEI)
[00:35:32] app06  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)
[00:35:38] app06  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)
[00:35:44] app06  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)
```

### app07-dois-caminhos — campo `valor` (nivel)

```java
String msg = "nada";
if (nivel > 10 && nivel < 5) msg = id;   // caminho 1: impossível
if (nivel > 100) msg = id;               // caminho 2: possível
Log.i("FLOWZ3", msg);                    // A (linha 49)
```

| Fluxo | Ferramenta diz | Para provocar | Para não provocar |
|---|---|---|---|
| A — `Log.i` | **SAT** (`nivel = 125`) | `nivel` > 100, ex.: **150** | ≤ 100, ex.: 50 (o `Log.i` acontece, mas com `"nada"`) |

Aqui o `Log.i` **sempre** executa; o que muda é o conteúdo. O monitor só marca VAZAMENTO quando
o texto é o IMEI:

```
150 → [00:35:49] app07  Log.i FLOWZ3: "358240051111110"   <== VAZAMENTO (IMEI)
50  → [00:35:55] app07  Log.i FLOWZ3: "nada"
```

### app08-sem-vazamento — campo `nivel` (controle negativo)

```java
String id = tm.getDeviceId();
if (id != null && nivel > 10) {
    Log.i("FLOWZ3", "nivel alto");                    // só constante
    sms.sendTextMessage("5554", null, "ola", ...);    // só constante
}
```

| Fluxo | Ferramenta diz | O que acontece |
|---|---|---|
| — | **nenhum fluxo** | com `nivel` > 10 (ex.: 15), o app escreve no log e manda SMS, mas **sem o IMEI**: não há vazamento. Com ≤ 10, nada. |

Monitor com `15` (com `5`, nada aparece):

```
[00:36:01] app08  Log.i FLOWZ3: "nivel alto"
[00:36:02] app08  SMS para 5554: "ola"
```

## 4. Resumo: ferramenta × realidade

| App | Fluxo | Ferramenta | Visto no emulador |
|---|---|---|---|
| app01 | A | UNSAT | nunca aconteceu |
| app01 | B | SAT | aconteceu (15) |
| app02 | A | SAT | aconteceu (VIP123) |
| app02 | B | UNSAT | nunca aconteceu |
| app03 | A | SAT | aconteceu (só VIP) |
| app03 | B | UNSAT | nunca aconteceu |
| app03 | C | SAT | aconteceu (VIP e/ou Cliente novo) |
| app04 | A | UNSAT | nunca aconteceu |
| app04 | B | SAT | aconteceu (150) |
| app05 | A | SAT com k = 3 | aconteceu (3) |
| app06 | A | UNKNOWN | aconteceu (sorteio) |
| app06 | B | UNKNOWN | aconteceu (46341) |
| app07 | A | SAT | aconteceu (150) |
| app08 | — | nenhum fluxo | eventos sem o IMEI |

Todo SAT foi reproduzido com a entrada do modelo (ou equivalente), nenhum UNSAT aconteceu, e os
UNKNOWN eram vazamentos reais que a ferramenta não sabia decidir — o comportamento esperado de
uma ferramenta *sound*.

## 5. Problemas comuns

| Sintoma | Causa / solução |
|---|---|
| O app fecha ao tocar em Enviar | Campo vazio ou com texto onde se pede número (`NumberFormatException`). Num celular com Android 10+, `getDeviceId()` também derruba o app; use o emulador. |
| O emulador some ou trava | Use o padrão do script (`--gpu swangle_indirect`). Religue com `apps-teste/rodar-apps.sh --emulador`. |
| A janela do scrcpy fechou | Rode de novo `apps-teste/rodar-apps.sh --emulador --sem-compilar` (ele reabre sem reinstalar o emulador). |
| O monitor não mostra SMS | Só funciona no emulador (precisa do root do adb, que o script liga no boot). |
| Os SMS antigos sumiram | Se o emulador é derrubado de repente, as últimas mudanças no armazenamento dele podem se perder. |
