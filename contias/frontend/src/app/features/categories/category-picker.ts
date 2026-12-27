import { Component, computed, DestroyRef, inject, input, signal, type OnChanges, type SimpleChanges } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { catchError, map, of, switchMap, timer } from 'rxjs';
import { CategoryApi, type Category } from './category-api';
import { copy } from '../../core/pt-PT';

const categoryDelayMs = 250;

@Component({
  selector: 'app-category-picker',
  imports: [ReactiveFormsModule],
  templateUrl: './category-picker.html'
})
export class CategoryPicker implements OnChanges {
  private readonly api = inject(CategoryApi);
  private readonly destroy = inject(DestroyRef);
  readonly t = copy;
  readonly selection = input.required<FormControl<string[]>>();
  readonly suggestions = input<Record<string, string>>({});
  readonly options = computed(() => Object.entries(this.suggestions()));
  readonly categoryQuery = new FormControl('', { nonNullable: true });
  readonly categoryStatus = signal<'all' | 'loading' | 'matches' | 'error'>('all');
  readonly catalog = input.required<Category[]>();
  groups: Category[] = [];
  children = new Map<string, Category[]>();
  labels = new Map<string, string>();

  constructor() {
    this.watchCategorySearch();
  }

  ngOnChanges(changes: SimpleChanges) {
    if (!changes['catalog']) return;
    this.labels = new Map(this.catalog().map(item => [item.code, item.label]));
    this.categoryQuery.reset();
  }

  private watchCategorySearch() {
    this.categoryQuery.valueChanges.pipe(
      map(value => value.trim()),
      switchMap(query => {
        if (!query) return of(this.catalog());
        this.categoryStatus.set('loading');
        return timer(categoryDelayMs).pipe(
          switchMap(() => this.api.catalog(query)),
          map(result => result.categories),
          catchError(() => of(null))
        );
      }),
      takeUntilDestroyed(this.destroy)
    ).subscribe(items => {
      if (!items) {
        this.categoryStatus.set('error');
        return;
      }
      this.showCategories(items);
      this.categoryStatus.set(this.categoryQuery.value.trim() ? 'matches' : 'all');
    });
  }

  private showCategories(items: Category[]) {
    this.children.clear();
    for (const item of items) {
      if (!item.parent) continue;
      const group = item.code.slice(0, 2);
      this.children.set(group, [...(this.children.get(group) ?? []), item]);
    }
    this.groups = this.catalog().filter(item => !item.parent && this.children.has(item.code));
  }

  ancestor(code: string) {
    return this.selection().value.some(value => value !== code && value.startsWith(code));
  }

  toggle(code: string) {
    const control = this.selection();
    const remaining = control.value.filter(value => !code.startsWith(value));
    if (!control.value.includes(code)) remaining.push(code);
    control.setValue(remaining.sort());
  }

  leaveCategories(event: FocusEvent) {
    const section = event.currentTarget;
    if (section instanceof HTMLElement && event.relatedTarget instanceof Node && section.contains(event.relatedTarget)) {
      return;
    }
    this.selection().markAsTouched();
  }
}
