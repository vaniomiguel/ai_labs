import { copy } from '../../core/pt-PT';

export function validateFile(file: File, limit: number) {
  if (file.size > limit) return copy.size;
  if (!file.size || !/\.(pdf|png|jpe?g|webp)$/i.test(file.name)) return copy.badFile;
  return '';
}
