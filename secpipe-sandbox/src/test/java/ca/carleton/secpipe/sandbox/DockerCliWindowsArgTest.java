package ca.carleton.secpipe.sandbox;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** {@link DockerCli#windowsArg}: the quoting that lets a {@code sh -c} script survive a Windows command line. */
class DockerCliWindowsArgTest {

    @Test
    void plainArgumentsAreLeftAlone() {
        assertThat(DockerCli.windowsArg("--read-only")).isEqualTo("--read-only");
        assertThat(DockerCli.windowsArg("type=bind,src=C:\\Users\\a b,dst=/x")).isEqualTo(
                "\"type=bind,src=C:\\Users\\a b,dst=/x\"");
        assertThat(DockerCli.windowsArg("C:\\dir\\")).isEqualTo("C:\\dir\\");
    }

    @Test
    void emptySpacesNewlinesAndQuotesAreQuotedAndEscaped() {
        assertThat(DockerCli.windowsArg("")).isEqualTo("\"\"");
        assertThat(DockerCli.windowsArg("echo \"a b\"\necho ok")).isEqualTo("\"echo \\\"a b\\\"\necho ok\"");
        // backslashes before a quote are doubled; a trailing run is doubled before the closing quote
        assertThat(DockerCli.windowsArg("x=\\\"q d\\")).isEqualTo("\"x=\\\\\\\"q d\\\\\"");
    }
}
