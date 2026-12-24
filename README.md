# Pulso

App Android pessoal que conversa por Bluetooth com smartwatches do protocolo NJJ (firmware `NJ-...`).

- Lê passos, distância, calorias, batimentos, oxigênio, pressão, sono e bateria.
- Repassa ao relógio as notificações dos apps escolhidos.
- Botões de música do relógio controlam Spotify, YT Music e YouTube.
- Avisos de Pix recebido, corrida, agenda e lembretes, com horário silencioso.
- Mostra quem está ligando, dispara fotos pelo relógio e guarda um QR (Pix ou link) nele.
- Lembretes, alarmes, limite de tela, chamada perdida e mensagens agrupadas.
- Interface em preto real, para gastar menos em tela AMOLED. Fonte: Anybody, licença OFL.
- Internet só para a previsão do tempo (Open-Meteo, CC BY 4.0). Os dados do dono não saem do celular.
- Entradas do dia, resumo da noite, foco, clima, rota, backup, widget, vídeo e áudio pelo relógio.

O APK é gerado pelo GitHub Actions e fica em **Releases**.

Comandos baseados na documentação de `newrizen/microwear-watch-ultra-protocol`, `The-Omid/Watchinese` e `pedrohsipriano/hub-saude`. Projeto sem ligação com o fabricante.

Cada versão traz dois arquivos:

- `meu-relogio.apk`: versão leve, instala direto pelo celular.
- `meu-relogio-completo.apk`: também repassa notificações. O Play Protect bloqueia a instalação pelo navegador, então precisa ser instalada pelo computador.
