import { registerLocaleData } from '@angular/common';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import localePt from '@angular/common/locales/pt';
import { ApplicationConfig, LOCALE_ID, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { routes } from './app.routes';
import { sessaoInterceptor } from './sessao/sessao-interceptor';

registerLocaleData(localePt, 'pt-BR'); // o Angular só traz o formato americano

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    { provide: LOCALE_ID, useValue: 'pt-BR' },
    // withComponentInputBinding: ?situacao=REPROCESSADA na URL preenche o input situacao() da tela.
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withInterceptors([sessaoInterceptor])),
  ],
};
