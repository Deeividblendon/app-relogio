package br.com.blendon.relogio;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Contas de tempo, em Java puro, para dar para testar fora do celular. */
final class Contas {
    static final int ABRIU = 1, SAIU = 2, APAGOU = 3;

    private Contas() {}

    /** Um momento do uso do celular: app aberto, app fechado ou tela apagada. */
    static final class Momento {
        final int tipo;
        final String pacote;
        final long quando;

        Momento(int tipo, String pacote, long quando) {
            this.tipo = tipo;
            this.pacote = pacote;
            this.quando = quando;
        }
    }

    /** Milissegundos de cada app na tela. O que ainda esta aberto conta ate agora. */
    static Map<String, Long> uso(List<Momento> momentos, long agora) {
        Map<String, Long> total = new HashMap<>();
        String aberto = null;
        long desde = 0;
        for (Momento m : momentos) {
            boolean fecha = m.tipo == APAGOU || m.tipo == ABRIU || m.pacote.equals(aberto);
            if (!fecha || m.tipo == ABRIU && m.pacote.equals(aberto)) continue;
            if (aberto != null) total.merge(aberto, m.quando - desde, Long::sum);
            aberto = m.tipo == ABRIU ? m.pacote : null;
            desde = m.quando;
        }
        if (aberto != null) total.merge(aberto, agora - desde, Long::sum);
        return total;
    }

    /** Quantos avisos ja cabem: o primeiro no limite e mais um a cada 15 minutos depois dele. */
    static int avisos(long usoMin, int limite) {
        return usoMin < limite ? 0 : 1 + (int) ((usoMin - limite) / 15);
    }

    /** Minutos que faltam para o proximo aviso. */
    static long falta(long usoMin, int limite) {
        return limite + 15L * avisos(usoMin, limite) - usoMin;
    }

    /** Alarmes do relogio: FF e quatro lugares de [ligado, tipo, dias, hora, minuto]. Tipo 1 toca uma vez; 3, toda semana. */
    static byte[] alarmes(List<int[]> lista) {
        byte[] d = new byte[21];
        d[0] = (byte) 0xFF;
        for (int i = 0; i < Math.min(4, lista.size()); i++) {
            int[] a = lista.get(i); // minuto do dia, todo dia (1) ou uma vez (0)
            int p = 1 + i * 5;
            d[p] = 1;
            d[p + 1] = (byte) (a[1] == 1 ? 3 : 1);
            d[p + 2] = (byte) (a[1] == 1 ? 0x7F : 0);
            d[p + 3] = (byte) (a[0] / 60);
            d[p + 4] = (byte) (a[0] % 60);
        }
        return d;
    }

    /** Texto de varias mensagens juntas. */
    static String juntas(int quantas, String ultima) {
        return quantas < 2 ? ultima : quantas + " mensagens. Última: " + ultima;
    }
}
