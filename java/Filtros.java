package br.com.blendon.relogio;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Decide o que merece chegar ao relogio. So Java puro, para dar para testar fora do celular. */
final class Filtros {
    private static final Pattern ENTRADA = Pattern.compile(
            "\\b(recebid[oa]s?|recebeu|recebemos|caiu na (sua )?conta|entrou na (sua )?conta|creditad[oa]s?|dinheiro na conta)\\b");
    private static final Pattern DINHEIRO = Pattern.compile("\\b(pix|transferencia|ted|deposito|pagamento|dinheiro)\\b|r\\$");
    private static final Pattern NAO_ENTRADA = Pattern.compile(
            "\\b(fatura|boleto|cupom|desconto|oferta|convite|limite|cobranca|pedido de|solicitacao|agendad[oa]|emprestimo|cartao|devolvid[oa] para)\\b"
            + "|\\brecebid[oa] por (?!pix|transferencia|ted)|\\bpix enviado\\b|\\btransferencia enviada\\b");
    private static final Pattern VALOR = Pattern.compile("(?i)R\\$\\s*[\\d.,]*\\d");

    private static final Pattern CORRIDA = Pattern.compile("\\b(motorista|motociclista|piloto|condutor|parceir[oa]|carro|moto|placa|corrida|viagem|embarque)\\b");
    private static final Pattern PROPAGANDA = Pattern.compile("\\b(desconto|cupom|promocao|oferta|off|gratis|economize|aproveite)\\b|%");
    private static final Pattern CHEGOU = Pattern.compile("\\b(chegou|esta no local|te esperando|aguardando voce|a sua espera)\\b");
    private static final Pattern CHEGANDO = Pattern.compile("\\b(chegando|quase la|esta perto)\\b");
    private static final Pattern CAMINHO = Pattern.compile("\\b(a caminho|aceitou|aceita|encontrado|encontramos|confirmad[oa])\\b");

    private Filtros() {}

    static String simples(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    static boolean entrada(String texto) {
        String s = simples(texto);
        return ENTRADA.matcher(s).find() && DINHEIRO.matcher(s).find() && !NAO_ENTRADA.matcher(s).find();
    }

    private static final Pattern CONTA = Pattern.compile("\\b(fatura|boleto|mensalidade|conta de|debito automatico)\\b");
    private static final Pattern VENCE = Pattern.compile("\\b(vence|vencem|venceu|vencendo|vencera|vencimento|fechou|fechada|em atraso|atrasad[oa]|disponivel)\\b");

    /** Fatura ou boleto chegando no vencimento. */
    static boolean fatura(String texto) {
        String s = simples(texto);
        return CONTA.matcher(s).find() && VENCE.matcher(s).find() && !PROPAGANDA.matcher(s).find();
    }

    /** A instrucao de rota sem as distancias, que mudam o tempo todo. */
    static String rota(String texto) {
        return simples(texto).replaceAll("\\d+([.,:]\\d+)?\\s*(km|m|min|h)?\\b", "").replaceAll("[^a-z]+", " ").trim();
    }

    /** O titulo e um numero de telefone, sinal de que nao esta nos contatos. */
    static boolean numero(String titulo) {
        return titulo.matches("[+(\\d][\\d\\s()\\-\u00A0\u2010\u2011\u202A\u202C]{7,}") && titulo.replaceAll("\\D", "").length() >= 8;
    }

    static String semValor(String texto) {
        return VALOR.matcher(texto).replaceAll("R\\$ ***");
    }

    /** Etapa da corrida, ou null quando nao e aviso de corrida (propaganda, por exemplo). */
    static String corrida(String texto) {
        String s = simples(texto);
        if (!CORRIDA.matcher(s).find() || PROPAGANDA.matcher(s).find()) return null;
        if (CHEGOU.matcher(s).find()) return "chegou";
        if (CHEGANDO.matcher(s).find()) return "chegando";
        return CAMINHO.matcher(s).find() ? "caminho" : null;
    }

    /** "HH:MM" em minutos, ou -1 se estiver errado. */
    static int minutos(String h) {
        if (h == null || !h.matches("([01]\\d|2[0-3]):[0-5]\\d")) return -1;
        return Integer.parseInt(h.substring(0, 2)) * 60 + Integer.parseInt(h.substring(3));
    }

    /** O fim nao conta. Quando o inicio e maior que o fim, o periodo atravessa a meia-noite. */
    static boolean dentro(int inicio, int fim, int agora) {
        if (inicio < 0 || fim < 0 || inicio == fim) return false;
        return inicio < fim ? agora >= inicio && agora < fim : agora >= inicio || agora < fim;
    }

    /** Nomes separados por virgula. Compara palavras inteiras, sem ligar para acento e maiuscula. */
    static boolean liberado(String nomes, String titulo) {
        String t = simples(titulo);
        for (String n : nomes.split(",")) {
            String s = simples(n.trim());
            if (!s.isEmpty() && Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(s) + "(?![\\p{L}\\d])").matcher(t).find()) return true;
        }
        return false;
    }
}
