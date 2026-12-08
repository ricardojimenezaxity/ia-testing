package com.axity.testmanagement.commons.management;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import com.axity.testmanagement.commons.management.ManagementFailure.InputError;

/** Framework-independent current definition and its invariants. */
public record Definition(String code, String name, String baseUrl, String title,
                         String instructions, String expectedText) {
  public enum Kind { PROJECT, APPLICATION, ENVIRONMENT, CASE }

  public Definition {
    code = code == null ? null : code.trim();
  }

  public List<InputError> errors(Kind kind, String sheet, Integer row) {
    var errors = new ArrayList<InputError>();
    check(errors, code, 80, "code", sheet, row);
    if (kind == Kind.CASE) {
      check(errors, title, 200, "title", sheet, row);
      check(errors, instructions, 8000, "instructions", sheet, row);
      check(errors, expectedText, 1000, "expectedText", sheet, row);
    } else {
      check(errors, name, 200, "name", sheet, row);
    }
    if (kind == Kind.ENVIRONMENT) {
      check(errors, baseUrl, 2048, "baseUrl", sheet, row);
      if (baseUrl != null && !baseUrl.isBlank()) {
        try {
          URI uri = new URI(baseUrl);
          if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
              || uri.getHost() == null || uri.getRawUserInfo() != null) {
            throw new URISyntaxException("", "Invalid HTTP URL");
          }
        } catch (URISyntaxException e) {
          errors.add(new InputError(sheet, row, "baseUrl", "URL", "Use an HTTP(S) URL without credentials."));
        }
      }
    }
    return errors;
  }

  public void validate(Kind kind) {
    var errors = errors(kind, null, null);
    if (!errors.isEmpty()) throw new ManagementFailure(400, "Invalid resource definition.", errors);
  }

  private static void check(List<InputError> errors, String value, int max, String field,
                            String sheet, Integer row) {
    if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > max || value.indexOf('\0') >= 0) {
      errors.add(new InputError(sheet, row, field, "VALUE", "Required nonblank text, maximum " + max + " characters; no NUL."));
    }
  }
}
