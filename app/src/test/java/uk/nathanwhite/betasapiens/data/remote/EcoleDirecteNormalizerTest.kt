package uk.nathanwhite.betasapiens.data.remote

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EcoleDirecteNormalizerTest {
    @Test fun gradesAreExtractedFromNestedFrenchPayloadWithoutPrivateFields() {
        val payload = JSONObject("""{"success":true,"data":{"token":"secret","eleve":{"nom":"PRIVATE"},"periodes":[{"periode":"Trimestre 1","disciplines":[{"discipline":"MATHEMATIQUES","notes":[{"id":101,"devoir":"Fonctions","date":"2026-09-12","valeur":"15,5","noteSur":"20","coef":"2"},{"id":102,"libelle":"Quiz","note":"8","bareme":"10"}]}]}]}}""")
        val grades = EcoleDirecteNormalizer.grades(payload)
        assertEquals(2, grades.size)
        assertEquals("MATHEMATIQUES", grades[0].subjectId)
        assertEquals(15.5, grades[0].score, 0.001)
        assertEquals(2.0, grades[0].coefficient, 0.001)
        assertEquals("Trimestre 1", grades[0].period)
        assertFalse(grades.joinToString().contains("PRIVATE"))
        assertFalse(grades.joinToString().contains("secret"))
        assertEquals(grades, EcoleDirecteNormalizer.grades(payload))
        val modified = JSONObject(payload.toString().replace("15,5", "16,5"))
        assertEquals(grades[0].id, EcoleDirecteNormalizer.grades(modified)[0].id)
        assertNotEquals(grades[0].score, EcoleDirecteNormalizer.grades(modified)[0].score)
    }

    @Test fun contentOfLessonIsNotHomeworkButNestedWorkToDoIs() {
        val payload = JSONObject("""{"data":{"2026-09-20":[{"matiere":{"libelle":"Mathématiques"},"contenuDeSeance":{"id":41,"titre":"Fonctions affines","contenu":"Cours : coefficient directeur","date":"2026-09-20"},"aFaire":{"idDevoir":42,"contenu":"Faire les exercices 4 à 6 page 32"}}]}}""")
        val homework = EcoleDirecteNormalizer.homework(payload)
        assertEquals(1, homework.size)
        assertEquals("Faire les exercices 4 à 6 page 32", homework.single().title)
        assertEquals("Mathématiques", homework.single().subject)
        assertTrue(homework.single().dueAt > 0L)
    }

    @Test fun datedDetailKeepsWorkToDoButNotLessonContent() {
        val payload = JSONObject("""{"details":[{"forDate":"2026-09-25","data":{"matiere":"MATHS","contenuDeSeance":{"titre":"Correction en classe","id":8},"aFaire":{"idDevoir":7,"contenu":"Faire les exercices"}}}]}""")
        val work = EcoleDirecteNormalizer.homework(payload)
        assertEquals(1, work.size)
        assertEquals("Faire les exercices", work.single().title)
    }

    @Test fun homeworkWithoutUpstreamIdKeepsItsExistingLocalIdentity() {
        val row = EcoleDirecteNormalizer.homework(JSONObject("""{"data":{"devoirs":[{"matiere":"MATHS","titre":"Exercices","date":"2026-09-20"}]}}""")).single()
        val oldIdentity = "MATHS|Exercices"
        val suffix = java.security.MessageDigest.getInstance("SHA-256").digest(oldIdentity.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        assertEquals("ed:homework:$suffix", row.id)
    }

    @Test fun encodedHomeworkInstructionIsReadableInsteadOfRandomCharacters() {
        val payload = JSONObject("""{"details":[{"code":200,"forDate":"2026-09-26","data":{"matiere":"MATHS","aFaire":{"idDevoir":17,"contenu":"PHA+RXhlcmNpY2VzIDQgw6AgNiBwYWdlIDMyPC9wPg=="}}}]}""")
        val homework = EcoleDirecteNormalizer.homework(payload)
        assertEquals(1, homework.size)
        assertEquals("Exercices 4 à 6 page 32", homework.single().title)
        assertEquals("Exercices 4 à 6 page 32", homework.single().description)
        assertFalse(homework.single().title.contains("PHA+"))
    }

    @Test fun malformedOrAbsentMarksAreDropped() {
        val payload = JSONObject("""{"data":{"notes":[{"valeur":"Abs","noteSur":20},{"valeur":12,"noteSur":0}]}}""")
        assertTrue(EcoleDirecteNormalizer.grades(payload).isEmpty())
    }

    @Test fun homeworkAndCoursesReceiveStablePrivacySafeIds() {
        val homework = EcoleDirecteNormalizer.homework(JSONObject("""{"data":{"devoirs":[{"id":5,"matiere":"MATHS","titre":"Exercices","date":"2026-09-20","pieceJointes":[{"id":9}]}]}}"""))
        assertEquals(1, homework.size)
        assertTrue(homework[0].id.startsWith("ed:homework:"))
        assertEquals(1, homework[0].attachmentCount)
        val courses = EcoleDirecteNormalizer.courses(JSONObject("""{"data":{"cours":[{"id":7,"matiere":"PHYSIQUE","start_date":"2026-09-20 09:00","end_date":"2026-09-20 10:00","salle":"B12","prof":"Mme X","isAnnule":true}]}}"""))
        assertEquals(1, courses.size)
        assertTrue(courses[0].cancelled)
        assertEquals("B12", courses[0].room)
        assertEquals(courses, EcoleDirecteNormalizer.courses(JSONObject("""{"data":{"cours":[{"id":7,"matiere":"PHYSIQUE","start_date":"2026-09-20 09:00","end_date":"2026-09-20 10:00","salle":"B12","prof":"Mme X","isAnnule":true}]}}""")))
    }
}
