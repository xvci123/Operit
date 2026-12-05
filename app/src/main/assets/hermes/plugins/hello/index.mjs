export const name = 'hermes-hello';

export function apply(ctx) {
  ctx.on('session/created', () => {
    process.stderr.write('### HERMES hello plugin 已装载\n');
  });
}

export default { name, apply };
