# ADR-01: Núcleo independente do JADE; agentes como adaptadores finos

## Decisão

O núcleo (leitura, normalização, fontes, pipeline, classificação, saída) é código Java comum, sem dependência do JADE. Os agentes JADE ficam como adaptadores finos do núcleo e são iniciados só pelo comando `massa serve-agents`.

## Alternativas

- Manter toda a lógica dentro de behaviours JADE (como na 0.99).
- Remover o JADE por completo.
- Trocar por Akka ou outro modelo de atores.

## Justificativa

Os behaviours do JADE são de thread única e a 0.99 tinha condições de corrida entre agentes (F-13). O JADE 4.6.0 é de dez/2022, sem manutenção ativa visível. Manter os agentes como adaptadores preserva a proposta original do projeto sem prender o núcleo ao framework.

## Consequências

- `massa annotate` e o servidor web não iniciam a plataforma JADE.
- O conteúdo ACL é JSON; nunca `setContentObject` (M2-T08).
- A plataforma JADE fica presa a 127.0.0.1 com `jade_imtp_leap_JICP_JICPServer_acceptlocalhostonly=true`, LOCAL_HOST e sem MTP ("nomtp"). `Profile.MTPS=""` e `jade_mtp_http_host` não bastaram (M0-T09).
- Versão do JADE trocada de 4.5.0 para 4.6.0 (M0-T04).
- O JAR embute o JADE (LGPL-2.1); ver ADR-15.

## Estado

Aceita.
