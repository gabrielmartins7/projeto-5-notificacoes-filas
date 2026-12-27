/** Roda antes de cada arquivo de teste (setupFiles, no angular.json). */
import { registerLocaleData } from '@angular/common';
import localePt from '@angular/common/locales/pt';

registerLocaleData(localePt, 'pt-BR');
