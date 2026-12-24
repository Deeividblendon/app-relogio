package br.com.blendon.relogio;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Quadro do relogio: BC | comando | tipo | tamanho | dados | soma dos dados. */
final class Quadros {
    static final int GRAVAR = 2;

    private Quadros() {}

    static byte[] montar(int comando, int tipo, byte[] dados) {
        byte[] q = new byte[dados.length + 5];
        q[0] = (byte) 0xBC;
        q[1] = (byte) comando;
        q[2] = (byte) tipo;
        q[3] = (byte) dados.length;
        int soma = 0;
        for (int i = 0; i < dados.length; i++) {
            q[4 + i] = dados[i];
            soma += dados[i] & 0xFF;
        }
        q[q.length - 1] = (byte) soma;
        return q;
    }

    /** Dados: tipo do app | tamanho do titulo | tamanho do texto | titulo | ": " | texto. */
    static byte[] notificacao(int tipoApp, String titulo, String texto, int maxTexto) {
        byte[] t = cortar(titulo, 40);
        byte[] x = cortar(texto, maxTexto);
        byte[] d = new byte[3 + t.length + 2 + x.length];
        d[0] = (byte) tipoApp;
        d[1] = (byte) t.length;
        d[2] = (byte) x.length;
        System.arraycopy(t, 0, d, 3, t.length);
        d[3 + t.length] = 0x3A;
        d[4 + t.length] = 0x20;
        System.arraycopy(x, 0, d, 5 + t.length, x.length);
        return montar(0x0B, GRAVAR, d);
    }

    /** Corta em bytes sem partir uma letra acentuada ou emoji no meio. */
    static byte[] cortar(String s, int max) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        if (b.length <= max) return b;
        int fim = max;
        fim -= 3; // espaco para as reticencias, que mostram que o texto foi cortado
        while (fim > 0 && (b[fim] & 0xC0) == 0x80) fim--;
        byte[] r = Arrays.copyOf(b, fim + 3);
        Arrays.fill(r, fim, fim + 3, (byte) '.');
        return r;
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    static byte[] deHex(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
}
