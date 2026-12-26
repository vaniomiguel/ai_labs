import { globSync, readFileSync } from 'node:fs';
import path from 'node:path';
import ts from 'typescript';

const httpPackage = '@angular/common/http';
const featuresDirectory = path.resolve('src/app/features');

function isFeatureApi(file) {
  return file.startsWith('src/app/features/') && file.endsWith('-api.ts');
}

function isInsideFeatures(file) {
  const relative = path.relative(featuresDirectory, file);
  return relative !== '..' && !relative.startsWith(`..${path.sep}`) && !path.isAbsolute(relative);
}

function boundaryViolation(file, specifier) {
  const allowedHttpInfrastructure = file === 'src/main.ts' || file === 'src/app/core/problem.ts';
  if ((specifier === httpPackage || specifier.startsWith(`${httpPackage}/`)) &&
      !allowedHttpInfrastructure && !isFeatureApi(file)) {
    return 'Use a typed feature API service for Angular HTTP access.';
  }
  if (file.startsWith('src/app/core/') && specifier.startsWith('.') &&
      isInsideFeatures(path.resolve(path.dirname(file), specifier))) {
    return 'Application core must stay independent of features.';
  }
}

const violations = [];
for (const filename of globSync('src/**/*.ts').sort()) {
  const file = filename.split(path.sep).join('/');
  const source = readFileSync(filename, 'utf8');
  const { importedFiles } = ts.preProcessFile(source, true, true);
  for (const { fileName: specifier } of importedFiles) {
    const violation = boundaryViolation(file, specifier);
    if (violation) violations.push(`${file} imports ${specifier}. ${violation}`);
  }
}

if (violations.length) {
  console.error(violations.join('\n'));
  process.exitCode = 1;
}
