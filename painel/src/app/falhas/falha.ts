/** Os formatos da API de notificações. Mudou lá, muda aqui: o TypeScript aponta tudo o que quebrou. */

export type Situacao = 'PENDENTE' | 'REPROCESSADA';

export interface FalhaResumo {
  id: number;
  motivo: string;
  rodadas: number;
  /** Data em texto, no padrão ISO. Exemplo: '2026-12-27T18:41:22Z'. O pipe date mostra no horário de quem olha. */
  falhouEm: string;
  /** Procure por ele nos logs dos dois serviços. Nulo em mensagens antigas ou postas à mão na fila. */
  rastreioId: string | null;
  reprocessadaEm: string | null;
  reprocessadaPor: number | null;
}

export interface PaginaDeFalhas {
  falhas: FalhaResumo[];
  /** Passe em antesDe para ver as mais antigas. Nulo = acabou. */
  proximo: number | null;
}

export interface FalhaDetalhe {
  falha: FalhaResumo;
  /** Texto, e não objeto: pode ser um JSON quebrado. */
  conteudo: string;
}
