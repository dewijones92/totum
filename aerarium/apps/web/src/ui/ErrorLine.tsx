import { strings } from '../strings.ts';

export const errorText = (e: unknown): string =>
  strings.common.error(e instanceof Error ? e.message : String(e));

export function ErrorLine({ error }: { error: string | null }) {
  return error ? <p className="error">{strings.common.error(error)}</p> : null;
}
