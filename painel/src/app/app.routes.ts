import { Routes } from '@angular/router';
import { sessaoGuard } from './sessao/sessao-guard';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'falhas' },
  {
    path: 'entrar',
    title: 'Entrar',
    loadComponent: () => import('./sessao/entrar').then((m) => m.Entrar),
  },
  {
    path: 'falhas',
    canActivate: [sessaoGuard], // vale para as duas telas de dentro
    children: [
      {
        path: '',
        title: 'Falhas',
        loadComponent: () => import('./falhas/lista-de-falhas').then((m) => m.ListaDeFalhas),
      },
      {
        path: ':id',
        title: 'Falha',
        loadComponent: () => import('./falhas/detalhe-da-falha').then((m) => m.DetalheDaFalha),
      },
    ],
  },
  // Endereço desconhecido. Tem que ser a última: a primeira rota que casa vence.
  { path: '**', redirectTo: 'falhas' },
];
