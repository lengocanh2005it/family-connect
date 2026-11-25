import boundaries from 'eslint-plugin-boundaries';
import tseslint from 'typescript-eslint';

// Enforces the dependency rule from FamilyConnect.md 6.6:
// presentation -> application -> domain; infrastructure -> application/domain.
export default tseslint.config(
  { ignores: ['dist', 'node_modules'] },
  ...tseslint.configs.recommended,
  {
    // Allow unused function parameters prefixed with _ (common for NestJS stubs/decorators)
    rules: {
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_' },
      ],
    },
  },
  {
    files: ['src/**/*.ts'],
    plugins: { boundaries },
    settings: {
      // typescript resolver maps './x.js' imports (ESM) back to './x.ts'
      'import/resolver': { typescript: { alwaysTryTypes: true } },
      'boundaries/elements': [
        { type: 'domain', pattern: 'src/modules/*/domain' },
        { type: 'application', pattern: 'src/modules/*/application' },
        { type: 'infrastructure', pattern: ['src/modules/*/infrastructure', 'src/infrastructure'] },
        { type: 'presentation', pattern: 'src/modules/*/presentation' },
        { type: 'shared', pattern: 'src/shared' },
      ],
    },
    rules: {
      'boundaries/dependencies': [
        'error',
        {
          default: 'disallow',
          policies: [
            { from: { element: { type: 'domain' } }, allow: { to: { element: { types: ['domain', 'shared'] } } } },
            {
              from: { element: { type: 'application' } },
              allow: { to: { element: { types: ['domain', 'application', 'shared'] } } },
            },
            {
              from: { element: { type: 'infrastructure' } },
              allow: { to: { element: { types: ['domain', 'application', 'infrastructure', 'shared'] } } },
            },
            {
              from: { element: { type: 'presentation' } },
              allow: { to: { element: { types: ['application', 'presentation', 'shared'] } } },
            },
          ],
        },
      ],
    },
  },
  {
    // domain: plain TypeScript only
    files: ['src/modules/*/domain/**/*.ts'],
    rules: {
      'no-restricted-imports': ['error', { patterns: ['@nestjs/*', '@prisma/*', 'fastify', '@fastify/*'] }],
    },
  },
  {
    // application: Nest only for @Injectable/@Inject; no ORM or HTTP server
    files: ['src/modules/*/application/**/*.ts'],
    rules: {
      'no-restricted-imports': ['error', { patterns: ['@prisma/*', 'fastify', '@fastify/*'] }],
    },
  },
);
