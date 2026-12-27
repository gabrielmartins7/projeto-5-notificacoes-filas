import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, signal } from '@angular/core';
import { form, FormField, FormRoot, required } from '@angular/forms/signals';
import { Router } from '@angular/router';
import { mensagemDoErro } from '../erro-da-api';
import { MensagemService } from '../mensagem-service';
import { SessaoService } from './sessao-service';

@Component({
  selector: 'app-entrar',
  imports: [FormField, FormRoot],
  template: `
    <h2 tabindex="-1">Entrar</h2>
    <p>Use o e-mail e a senha da carteira. É preciso ser administrador.</p>

    <!-- [formRoot] cuida do submit: impede o recarregamento da página, valida e chama o "action". -->
    <form [formRoot]="formulario">
      <!-- autocomplete com estes nomes: é como o gerenciador de senhas reconhece os campos. -->
      <label for="email">E-mail</label>
      <input
        id="email"
        type="email"
        autocomplete="username"
        [formField]="formulario.email"
        [attr.aria-invalid]="faltou(formulario.email) || null"
        [attr.aria-describedby]="faltou(formulario.email) ? 'erro-email' : null"
      />
      @if (faltou(formulario.email)) {
        <span id="erro-email" class="erro">informe o e-mail</span>
      }

      <label for="senha">Senha</label>
      <input
        id="senha"
        type="password"
        autocomplete="current-password"
        [formField]="formulario.senha"
        [attr.aria-invalid]="faltou(formulario.senha) || null"
        [attr.aria-describedby]="faltou(formulario.senha) ? 'erro-senha' : null"
      />
      @if (faltou(formulario.senha)) {
        <span id="erro-senha" class="erro">informe a senha</span>
      }

      <button type="submit">{{ formulario().submitting() ? 'Entrando...' : 'Entrar' }}</button>
    </form>

    <!-- role="alert": o leitor de tela lê na hora. -->
    @if (erro(); as erro) {
      <p role="alert" class="erro">{{ erro }}</p>
    }
  `,
  styles: `
    form {
      display: grid;
      gap: 0.5rem;
      max-width: 24rem;
    }
    button {
      margin-top: 0.5rem;
    }
  `,
})
export class Entrar {
  private readonly sessaoService = inject(SessaoService);
  private readonly mensagemService = inject(MensagemService);
  private readonly router = inject(Router);

  /** Vem do ?voltar= da URL: para onde a pessoa ia quando o login apareceu. */
  readonly voltar = input<string>();

  private readonly campos = signal({ email: '', senha: '' });
  protected readonly erro = signal<string | undefined>(undefined);

  protected readonly formulario = form(
    this.campos,
    (campos) => {
      required(campos.email);
      required(campos.senha);
    },
    {
      submission: {
        action: () => this.entrar(),
        onInvalid: () => this.formulario().errorSummary()[0]?.fieldTree().focusBoundControl(),
      },
    },
  );

  /** Só depois de sair do campo ou de tentar entrar: abrir a tela já cheia de erros só atrapalha. */
  protected faltou(campo: typeof this.formulario.email): boolean {
    return campo().touched() && campo().invalid();
  }

  private async entrar(): Promise<undefined> {
    this.erro.set(undefined);
    this.mensagemService.limpar();
    try {
      await this.sessaoService.entrar(this.campos());
      // navigateByUrl só anda por dentro da aplicação: um ?voltar=https://outro-site.com não leva a lugar nenhum.
      await this.router.navigateByUrl(this.voltar() ?? '/falhas');
    } catch (erro) {
      const senhaErrada = erro instanceof HttpErrorResponse && erro.status === 401;
      this.erro.set(senhaErrada ? 'E-mail ou senha incorretos.' : mensagemDoErro(erro));
    }
    return undefined;
  }
}
