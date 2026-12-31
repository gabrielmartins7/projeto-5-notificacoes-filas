package io.github.gabrielmartins7.notificacoes.aparelho;

import java.util.List;

import org.springframework.stereotype.Service;

/**
 * Qual celular é de quem. A regra: <b>um celular é de uma pessoa só, a última que entrou nele</b>.
 * <pre>
 * a Ana entra        cXyz... é da Ana
 * o João entra       cXyz... passa a ser do João, mesmo que a saída da Ana nunca tenha chegado aqui
 * </pre>
 * Por isso quem resolve é o servidor. O app da Ana pode sair sem internet, travar ou ser desinstalado, e não avisar.
 */
@Service
public class AparelhoService {

	/** Quem troca de celular deixa o antigo para trás. Só os últimos usados recebem. */
	private static final int NO_MAXIMO = 5;

	private final AparelhoRepository aparelhoRepository;

	AparelhoService(AparelhoRepository aparelhoRepository) {
		this.aparelhoRepository = aparelhoRepository;
	}

	void registrar(String fid, long usuarioId) {
		aparelhoRepository.salvar(fid, usuarioId);
	}

	/** Só apaga se o celular ainda for DELA: a saída atrasada da Ana não pode tirar os avisos do João. */
	void sair(String fid, long usuarioId) {
		aparelhoRepository.apagar(fid, usuarioId);
	}

	public List<String> buscarFids(long usuarioId) {
		return aparelhoRepository.buscarFids(usuarioId, NO_MAXIMO);
	}

	/** O Firebase disse que este endereço não existe mais, seja de quem for. */
	public void esquecer(String fid) {
		aparelhoRepository.apagar(fid);
	}

}
