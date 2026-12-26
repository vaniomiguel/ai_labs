import { Component } from '@angular/core';
import { RouterLink, RouterOutlet } from '@angular/router';
import { copy } from './core/pt-PT';

@Component({
  selector: 'app-root',
  imports: [RouterLink, RouterOutlet],
  template: `
    <header>
      <nav class="wrap">
        <a class="brand" routerLink="/">
          <svg width="35" height="35" viewBox="0 0 36 36" aria-hidden="true">
            <rect width="36" height="36" rx="10" fill="#006956"/>
            <path d="M25 10H15L9 16v10h12l6-6H15v-4h5Z" fill="#fff"/>
            <path d="M22 17h6v-6Z" fill="#bcf68a"/>
          </svg>Contias
        </a>
        <a class="nav-link" routerLink="/">{{ t.title }}</a>
      </nav>
    </header>
    <main class="wrap"><router-outlet /></main>
  `
})
export class App { readonly t = copy; }
