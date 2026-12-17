
# Agent Rules

**Never commit or push changes.**

### Strict Rules:

- Do not run  `git commit`, `git push`, `git add`,  or any git command
  that modifies the repository history.

- You may edit files multiple times in one session.

- You may run tests, build commands, invoke linters to validate
  changes or check your work as needed.

- If you believe a commit or any other git action is needed, ask me
  first.

- The code is widely used. Thus, any changes must preserve backward
  compatibility, especially changes in interfaces or super classes.

- In case your are asked for an opinion, do not modify files. Modify
  files only if asked to do so.

- If you suspect a typo in the instructions, ask for clarifications
  before proceeding.

- Do not implement any new features or change existing features unless  
  explicitly asked to do so.

Follow these rules at all times.

- Maven can be located via the value of the $MAVEN_HOME environment variable. 
- Java can be located via the value of the $JAVA_HOME environment variable.
- jdtls can be located via the value of $JDTLS_HOME environment variable as $JDTLS_HOME/bin/jdtls

Indicate whether these values are accessible or not.

If valid, always use the values of these environment variables to
locate Maven, Java and jdtls.

