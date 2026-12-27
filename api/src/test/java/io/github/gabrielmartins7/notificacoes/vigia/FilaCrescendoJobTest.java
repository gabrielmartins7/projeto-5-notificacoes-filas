package io.github.gabrielmartins7.notificacoes.vigia;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

/** A regra do alerta, sem broker nenhum: as medidas são escolhidas por nós. O limite é 100, por 2 medidas seguidas. */
@ExtendWith(OutputCaptureExtension.class)
class FilaCrescendoJobTest {

	@Test
	void picoQuePassaSozinhoNaoAlerta(CapturedOutput log) {
		medir(20L, 350L, 40L, 350L, 40L);

		assertThat(log).doesNotContain("ALERTA").doesNotContain("voltou ao normal");
	}

	@Test
	void alertaUmaVezEAvisaQuandoNormaliza(CapturedOutput log) {
		medir(350L, 420L, 600L, 700L, 90L, 20L);

		assertThat(vezes(log, "ALERTA: fila do Teste crescendo, com 420 mensagens")).isEqualTo(1);
		assertThat(vezes(log, "ALERTA")).isEqualTo(1);
		assertThat(vezes(log, "voltou ao normal: 90")).isEqualTo(1);
	}

	@Test
	void segundoProblemaAlertaDeNovo(CapturedOutput log) {
		medir(350L, 350L, 0L, 350L, 350L);

		assertThat(vezes(log, "ALERTA")).isEqualTo(2);
	}

	/** Cem é o limite: só ACIMA dele preocupa. */
	@Test
	void exatamenteNoLimiteNaoAlerta(CapturedOutput log) {
		medir(100L, 100L, 100L);

		assertThat(log).doesNotContain("ALERTA");
	}

	/** Cenário: um broker não responde. Esperado: o log diz uma vez, e o outro continua sendo medido. */
	@Test
	void brokerForaNaoImpedeDeMedirOOutro(CapturedOutput log) {
		MedidorClient quebrado = new MedidorClient() {

			@Override
			public String broker() {
				return "Quebrado";
			}

			@Override
			public long esperando() {
				throw new IllegalStateException("sem conexão");
			}

		};
		FilaCrescendoJob job = new FilaCrescendoJob(List.of(quebrado, medidor(350L, 350L, 350L)),
				new VigiaProperties(100, 2));

		job.medir();
		job.medir();
		job.medir();

		assertThat(vezes(log, "Não consigo medir o Quebrado")).isEqualTo(1);
		assertThat(vezes(log, "ALERTA: fila do Teste")).isEqualTo(1);
	}

	private static void medir(Long... medidas) {
		FilaCrescendoJob job = new FilaCrescendoJob(List.of(medidor(medidas)), new VigiaProperties(100, 2));
		for (int i = 0; i < medidas.length; i++) {
			job.medir();
		}
	}

	private static MedidorClient medidor(Long... medidas) {
		Deque<Long> fila = new ArrayDeque<>(List.of(medidas));
		return new MedidorClient() {

			@Override
			public String broker() {
				return "Teste";
			}

			@Override
			public long esperando() {
				return fila.poll();
			}

		};
	}

	private static long vezes(CapturedOutput log, String texto) {
		return log.toString().lines().filter(linha -> linha.contains(texto)).count();
	}

}
