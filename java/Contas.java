package br.com.blendon.relogio;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    /** Dados de um quadro inteiro do relogio, ou null se veio partido ou com a soma errada. */
    static int[] dados(byte[] b) {
        if (b.length < 5 || (b[0] & 0xFF) != 0xBC || b.length != (b[3] & 0xFF) + 5) return null;
        int[] d = new int[b.length - 5];
        int soma = 0;
        for (int i = 0; i < d.length; i++) soma += d[i] = b[4 + i] & 0xFF;
        return (soma & 0xFF) == (b[b.length - 1] & 0xFF) ? d : null;
    }

    static long u32(int[] d, int i) {
        return d[i] | (long) d[i + 1] << 8 | (long) d[i + 2] << 16 | (long) d[i + 3] << 24;
    }

    /** Minutos dormidos (leve mais profundo), ou 0. */
    static long sono(int[] d) {
        if (d.length < 20) return 0;
        long total = u32(d, 16) - u32(d, 12), min = u32(d, 4) + u32(d, 8);
        if (total <= 0 || total > 86400) return 0;
        if (min * 60 > total + 600) { // totais estranhos: soma pelas fases
            min = 0;
            for (int i = 20; i + 1 < d.length; i += 2) if (d[i] != 0) min += d[i + 1];
        }
        return min;
    }

    private static final Pattern VALOR = Pattern.compile("R\\$\\s*(\\d{1,3}(?:\\.\\d{3})+|\\d+)(?:,(\\d{2}))?(?!\\d)");

    /** Primeiro valor em reais do texto, em centavos, ou 0. */
    static long centavos(String texto) {
        Matcher m = VALOR.matcher(texto.replace('\u00A0', ' '));
        if (!m.find()) return 0;
        String inteiro = m.group(1).replace(".", "");
        if (inteiro.length() > 9) return 0;
        return Long.parseLong(inteiro) * 100 + (m.group(2) == null ? 0 : Integer.parseInt(m.group(2)));
    }

    /** Aceita "1990-12-24" e "--12-24", os dois jeitos da agenda de contatos. */
    static boolean aniversario(String data, int mes, int dia) {
        if (data == null) return false;
        Matcher m = Pattern.compile("(?:\\d{4}|-)-(\\d{2})-(\\d{2}).*").matcher(data.trim());
        return m.matches() && Integer.parseInt(m.group(1)) == mes && Integer.parseInt(m.group(2)) == dia;
    }

    /** Codigo mundial do tempo para o desenho do relogio. Os numeros do relogio ainda nao foram conferidos. */
    static int icone(int codigo) {
        if (codigo <= 1) return 0; // sol
        if (codigo <= 3) return 1; // nuvens
        if (codigo <= 48) return 2; // neblina
        return codigo >= 95 ? 4 : 3; // tempestade ou chuva
    }

    /** Dias ate a proxima vez. Bit 0 e domingo. Sem dias marcados, vale o proximo horario que vier. */
    static int diasAte(int hoje, boolean jaPassou, int dias) {
        for (int i = jaPassou ? 1 : 0; i <= 7; i++) if (dias == 0 || (dias >> (hoje + i) % 7 & 1) == 1) return i;
        return 1;
    }

    /** Quanto tempo leva para ler o texto em voz alta, em milissegundos. */
    static long leitura(String texto, int palavrasPorMinuto) {
        return Math.max(1, texto.trim().split("\\s+").length) * 60000L / palavrasPorMinuto;
    }

    /** Texto de varias mensagens juntas. */
    static String juntas(int quantas, String ultima) {
        return quantas < 2 ? ultima : quantas + " mensagens. Última: " + ultima;
    }
}
