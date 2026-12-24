(ns frontend.components.callout-test
  (:require [cljs.test :refer [deftest is testing]]
            [frontend.components.callout :as callout]))

(deftest parse-callout
  (testing "title and body"
    (is (= {:type "warning"
            :fold nil
            :title [["Plain" "Careful"]]
            :body [["Paragraph" [["Plain" "body"]]]]}
           (callout/parse [["Paragraph" [["Plain" "[!WARNING] Careful"] ["Break_Line"] ["Plain" "body"]]]]))))
  (testing "foldable without title"
    (is (= {:type "note" :fold "-" :title [] :body [["Paragraph" [["Plain" "x"]]]]}
           (callout/parse [["Paragraph" [["Plain" "[!note]-"]]] ["Paragraph" [["Plain" "x"]]]]))))
  (testing "plain quote is not a callout"
    (is (nil? (callout/parse [["Paragraph" [["Plain" "just a quote"]]]])))))

(deftest callout-kind
  (is (= "danger" (callout/kind "Error")))
  (is (= "note" (callout/kind "unknown")))
  (is (= "tip" (callout/kind "tip"))))

(deftest split-columns-on-blank-quote-line
  (is (= [["Paragraph" [["Plain" "left"]]] ["Paragraph" [["Plain" "right"]]]]
         (callout/split-columns [["Paragraph" [["Plain" "left"] ["Break_Line"] ["Break_Line"] ["Plain" "right"]]]])))
  (is (= [["Paragraph" [["Plain" "a"] ["Break_Line"] ["Plain" "b"]]]]
         (callout/split-columns [["Paragraph" [["Plain" "a"] ["Break_Line"] ["Plain" "b"]]]]))))

(deftest enter-action-in-callout
  (testing "continue the body on a quoted line"
    (is (= {:insert "\n> "} (callout/enter-action "> [!note] Title" 15)))
    (is (= {:insert "\n> "} (callout/enter-action "> [!note]\n> body" 16))))
  (testing "empty quoted line leaves the callout"
    (is (= {:value "> [!note]\n> body" :pos 16}
           (callout/enter-action "> [!note]\n> body\n> " 19))))
  (testing "jump to an existing empty body line instead of adding one"
    (is (= {:move-to 19} (callout/enter-action "> [!note]- Title\n> " 16))))
  (testing "columns: empty line starts a new column"
    (is (= {:insert "\n> "} (callout/enter-action "> [!columns]\n> a\n> " 19))))
  (testing "not a callout or cursor mid-line"
    (is (nil? (callout/enter-action "> plain quote" 13)))
    (is (nil? (callout/enter-action "> [!note] Title" 5)))))

(deftest stray-quote-marker
  (is (true? (callout/stray-quote-marker? ["Paragraph" [["Plain" ">"]]])))
  (is (false? (callout/stray-quote-marker? ["Paragraph" [["Plain" "> a"]]]))))
