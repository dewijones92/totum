// Prints the ending in plain words of a pull request, or null. The comments come in as JSON; the shared rules read them (ADR 356).
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const [rules, number] = process.argv.slice(2);
const { plainWordsFrom } = await import(pathToFileURL(resolve(rules, 'lib/judge.mjs')));
console.log(JSON.stringify(plainWordsFrom(JSON.parse(readFileSync(0, 'utf8')), Number(number))));
