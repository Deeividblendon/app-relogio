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
        int h = horarios(d);
        if (h < 0) return 0;
        long total = (u32(d, h + 4) - u32(d, h)) / 60, min = 0;
        for (int i = 4; i < h; i += 4) min += u32(d, i); // o primeiro total e o tempo acordado
        if (min <= 0 || min > total + 10) { // totais estranhos: soma pelas fases
            min = 0;
            for (int i = h + 8; i + 1 < d.length; i += 2) if (d[i] != 0) min += d[i + 1];
        }
        return min > total + 10 ? 0 : min;
    }

    /** Onde estao o inicio e o fim da noite. Antes deles vem tres ou quatro totais, conforme o relogio mande ou nao o sono REM. */
    static int horarios(int[] d) {
        for (int i = 12; i <= 16 && i + 8 <= d.length; i += 4) {
            long a = u32(d, i), b = u32(d, i + 4);
            if (a > 1_600_000_000L && b > a && b - a <= 86400) return i;
        }
        return -1;
    }

    /** Junta os pedacos de um quadro que veio partido. Devolve o quadro inteiro, ou null se ainda falta. */
    static final class Remonta {
        private byte[] parte = new byte[0];

        byte[] juntar(byte[] b) {
            boolean comeca = b.length >= 4 && (b[0] & 0xFF) == 0xBC;
            if (parte.length == 0 && !comeca) return null;
            if (parte.length > 0 && comeca && dados(b) != null) parte = new byte[0]; // o anterior se perdeu
            byte[] t = java.util.Arrays.copyOf(parte, parte.length + b.length);
            System.arraycopy(b, 0, t, parte.length, b.length);
            int falta = (t[3] & 0xFF) + 5 - t.length;
            parte = falta > 0 ? t : new byte[0];
            return falta == 0 ? t : null;
        }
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

    /** "Nublado" conta tambem a nuvem alta e fina, que deixa o sol passar. Sem nuvem baixa ou media que tampe o ceu, vira parcial. */
    static int ceu(int codigo, int nuvens) {
        return codigo == 3 && nuvens < 60 ? 2 : codigo;
    }

    /**
     * Codigo mundial do tempo (WMO) para o desenho do relogio. Conferido no relogio: 0 nenhum, 1 claro, 2 parcialmente nublado,
     * 3 nublado, 4 chuva, 5 trovoada, 6 chuva leve, 7 chuva moderada, 8 chuva com neve, 9 neve leve, 10 neve pesada,
     * 11 tempestade de areia, 12 neblina.
     */
    static int icone(int codigo) {
        switch (codigo) {
            case 0: case 1: return 1;
            case 2: return 2;
            case 3: return 3;
            case 45: case 48: return 12;
            case 51: case 53: case 55: case 61: case 80: return 6;
            case 63: case 81: return 7;
            case 65: case 82: return 4;
            case 56: case 57: case 66: case 67: return 8;
            case 71: case 73: case 77: case 85: return 9;
            case 75: case 86: return 10;
            case 95: case 96: case 99: return 5;
            default: return 0;
        }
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
