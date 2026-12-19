# ADR-01: Núcleo independente do JADE; agentes como adaptadores finos

## Decisão

O núcleo (leitura, normalização, fontes, pipeline, classificação, saída) é código Java comum, sem dependência do JADE. Os agentes JADE ficam como adaptadores finos do núcleo e são iniciados só pelo comando `massa serve-agents`.

## Alternativas

- Manter toda a lógica dentro de behaviours JADE (como na 0.99).
- Remover o JADE por completo.
- Trocar por Akka ou outro modelo de atores.

## Justificativa

Os behaviours do JADE são de thread única e a 0.99 tinha condições de corrida entre agentes (F-13). O JADE não tem manutenção ativa visível (a última versão, 4.6.0, é de dez/2022 e só existe no repositório do próprio projeto). Manter os agentes como adaptadores preserva a proposta original do projeto sem prender o núcleo ao framework.

## Consequências

- `massa annotate` e o servidor web não iniciam a plataforma JADE.
- O conteúdo ACL é JSON; nunca `setContentObject` (M2-T08).
- A plataforma JADE fica presa a 127.0.0.1 com `jade_imtp_leap_JICP_JICPServer_acceptlocalhostonly=true`, LOCAL_HOST e sem MTP ("nomtp"). `Profile.MTPS=""` e `jade_mtp_http_host` não bastaram (M0-T09).
- Versão do JADE trocada de 4.5.0 para 4.6.0 (M0-T04) e depois para 4.3 (`net.sf.ingenias:jade`, Maven Central), porque o repositório Maven do JADE (jade.tilab.com) não responde no GitHub Actions e a 4.6.0 não está em repositório público. A API usada pelos agentes é a mesma nas duas versões; os 288 testes passam.
- O JAR embute o JADE (LGPL-2.1); ver ADR-15.

## Estado

Aceita.
