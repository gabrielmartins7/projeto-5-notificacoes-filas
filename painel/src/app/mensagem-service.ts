import { Service, signal } from '@angular/core';

/**
 * Uma mensagem rápida que sobrevive à troca de tela. Exemplo: o detalhe reprocessa, volta para a lista, e é lá que
 * aparece "Falha 7 devolvida à fila". Quem mostra é o App, que nunca é destruído.
 */
@Service()
export class MensagemService {
  private readonly texto = signal('');
  private temporizador: ReturnType<typeof setTimeout> | undefined;

  readonly atual = this.texto.asReadonly();

  mostrar(texto: string): void {
    clearTimeout(this.temporizador);
    this.texto.set(texto);
    this.temporizador = setTimeout(() => this.limpar(), 10_000);
  }

  limpar(): void {
    clearTimeout(this.temporizador);
    this.texto.set('');
  }
}
