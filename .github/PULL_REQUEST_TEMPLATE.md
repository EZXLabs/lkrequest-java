## What and why

<!-- What does this change, and why? Link the issue it addresses, if there is one. -->

## Checklist

- [ ] `mvn test -Dlkrequest.it.network=false` passes, and so does `mvn test` if the change touches networking
- [ ] Tests are added or updated
- [ ] `mvn -Prelease javadoc:javadoc` passes if public API changed
- [ ] User-visible changes have an entry in `CHANGELOG.md`; `README.md` and `README-zh.md` mention new public API
- [ ] Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/)
- [ ] The bundled native libraries are unchanged
