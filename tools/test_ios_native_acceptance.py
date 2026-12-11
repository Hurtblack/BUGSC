import unittest

from run_ios_native_acceptance import evaluate_result


KEYCHAIN = ("keychainRoundTripIsIsolatedByAcceptanceUuidAndAccount "
            "(com.euedrc.bugsc.client.IosCredentialNamespaceTest)")


def completed_log(include_keychain=True):
    cases = [f"fixtureCase{index} (FixtureSuite)" for index in range(118)]
    cases.append(KEYCHAIN if include_keychain else "anotherFixtureCase (FixtureSuite)")
    return "\n".join(f"Passed: {case}" for case in cases) + "\nTesting finished\n"


class NativeAcceptanceResultTest(unittest.TestCase):
    def test_complete_suite_with_keychain_passes(self):
        self.assertTrue(evaluate_result(completed_log(), 0, 119)[1])

    def test_a_single_completed_keychain_test_does_not_replace_the_suite(self):
        self.assertFalse(evaluate_result(f"Passed: {KEYCHAIN}\nTesting finished\n", 0, 119)[1])

    def test_a_complete_count_without_keychain_is_rejected(self):
        self.assertFalse(evaluate_result(completed_log(False), 0, 119)[1])

    def test_launch_failure_test_failure_and_incomplete_output_are_rejected(self):
        self.assertFalse(evaluate_result(completed_log(), 1, 119)[1])
        self.assertFalse(evaluate_result(completed_log() + "Failed: fixture (FixtureSuite)\n", 0, 119)[1])
        self.assertFalse(evaluate_result(completed_log().replace("Testing finished\n", ""), 0, 119)[1])

    def test_unanchored_record_lookalikes_do_not_count(self):
        text = "prefix " + completed_log().replace("\nPassed: ", "\nprefix Passed: ")
        self.assertFalse(evaluate_result(text, 0, 119)[1])

    def test_repeated_records_do_not_replace_distinct_tests(self):
        text = f"Passed: {KEYCHAIN}\n" * 119 + "Testing finished\n"
        self.assertFalse(evaluate_result(text, 0, 119)[1])


if __name__ == "__main__":
    unittest.main()
